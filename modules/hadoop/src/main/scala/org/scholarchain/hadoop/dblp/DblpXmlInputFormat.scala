package org.scholarchain.hadoop.dblp

import java.io.InputStream
import java.nio.charset.Charset
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{LongWritable, Text}
import org.apache.hadoop.io.compress.{
  CodecPool,
  CompressionCodec,
  CompressionCodecFactory,
  Decompressor,
  SplitCompressionInputStream,
  SplittableCompressionCodec
}
import org.apache.hadoop.mapreduce.{InputSplit, JobContext, RecordReader, TaskAttemptContext}
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, FileSplit}

/** Configuration keys of the DBLP input format. */
object DblpInputKeys {

  /** Records longer than this many bytes are not buffered; the job rejects them. */
  val MaxRecordBytes: String = "scholarchain.dblp.input.maxRecordBytes"
  val DefaultMaxRecordBytes: Int = 16 * 1024 * 1024

  /** Character set of the record bytes. The DBLP dump declares ISO-8859-1. */
  val Charset: String = "scholarchain.dblp.input.charset"
  val DefaultCharset: String = "ISO-8859-1"

  /** The longest comment, declaration or CDATA section that counts as markup. A longer one is read
    * as plain text and reported (see [[DblpRecordScanner]]).
    */
  val MaxMarkupBytes: String = "scholarchain.dblp.input.maxMarkupBytes"

  /** How many bytes before its start an uncompressed split reads, to know whether it starts inside
    * a comment, declaration or CDATA section. Default: four times the markup limit, which is more
    * than the longest markup, so the state at the split start is exact.
    */
  val LookBehindBytes: String = "scholarchain.dblp.input.lookBehindBytes"
}

/** Marks put in front of the value for a record that cannot be parsed normally. A NUL byte cannot
  * occur in an XML document, so a mark never collides with record text.
  */
object DblpFrameMarks {
  val Oversize: String = "\u0000OVERSIZE:"
  val Unterminated: String = "\u0000UNTERMINATED:"

  /** `\u0000MARKUP:<comment|declaration>:` followed by the first bytes of markup with no end. */
  val Markup: String = "\u0000MARKUP:"
}

/** Reads complete DBLP top-level records (H2). A record is never split across mappers: a split owns
  * every record whose start tag lies in the split and reads the record to its end tag even if that
  * lies in the next split; it ignores bytes before its first start tag.
  *
  * Input may be `.xml`, `.xml.bz2` (splittable, by bzip2 block) or `.xml.gz` (one split, for tests
  * and small inputs).
  *
  * Key: byte offset of the record's start tag (for compressed input, a position that is only
  * ordered within a split). Value: the record's XML text.
  */
class DblpXmlInputFormat extends FileInputFormat[LongWritable, Text] {

  override def isSplitable(context: JobContext, file: Path): Boolean = {
    val codec = new CompressionCodecFactory(context.getConfiguration).getCodec(file)
    codec == null || codec.isInstanceOf[SplittableCompressionCodec]
  }

  override def createRecordReader(
      split: InputSplit,
      context: TaskAttemptContext
  ): RecordReader[LongWritable, Text] = new DblpXmlRecordReader
}

class DblpXmlRecordReader extends RecordReader[LongWritable, Text] {
  private val key = new LongWritable()
  private val value = new Text()
  private var scanner: DblpRecordScanner = null
  private var limit = 0L
  private var inclusive = false
  private var charset: Charset = null
  private var stream: InputStream = null
  private var decompressor: Decompressor = null
  private var start = 0L
  private var end = 0L
  private var done = false

  override def initialize(genericSplit: InputSplit, context: TaskAttemptContext): Unit = {
    val split = genericSplit.asInstanceOf[FileSplit]
    val conf = context.getConfiguration
    val maxBytes = conf.getInt(DblpInputKeys.MaxRecordBytes, DblpInputKeys.DefaultMaxRecordBytes)
    val maxMarkup =
      conf.getInt(DblpInputKeys.MaxMarkupBytes, DblpRecordScanner.DefaultMaxMarkupBytes)
    val lookBehind = conf.getLong(DblpInputKeys.LookBehindBytes, 4L * maxMarkup)
    charset = Charset.forName(conf.get(DblpInputKeys.Charset, DblpInputKeys.DefaultCharset))
    start = split.getStart
    end = start + split.getLength
    val path = split.getPath
    val fileIn = path.getFileSystem(conf).open(path)
    val codec: CompressionCodec = new CompressionCodecFactory(conf).getCodec(path)
    codec match {
      case null =>
        // Read a few bytes before the split start, so that the scanner knows whether the start lies
        // inside a comment, declaration or CDATA section. Frames before `start` are read and not
        // returned: they belong to the previous split.
        val from = math.max(0L, start - lookBehind)
        fileIn.seek(from)
        stream = fileIn
        scanner = new DblpRecordScanner(fileIn, from, None, maxBytes, start, maxMarkup)
        limit = end
        inclusive = false
      case splittable: SplittableCompressionCodec =>
        decompressor = CodecPool.getDecompressor(codec)
        val cIn: SplitCompressionInputStream = splittable.createInputStream(
          fileIn,
          decompressor,
          start,
          end,
          SplittableCompressionCodec.READ_MODE.BYBLOCK
        )
        stream = cIn
        // For a compressed split the owner position is the compressed position that the codec
        // advertises per bzip2 block, the same rule that Hadoop's own line reader relies on.
        // No look-behind for a compressed split: the bytes before a bzip2 block are not at hand. A
        // block that starts inside markup longer than a few bytes is the documented limit.
        scanner = new DblpRecordScanner(
          cIn,
          cIn.getAdjustedStart,
          Some(() => cIn.getPos),
          maxBytes,
          Long.MinValue,
          maxMarkup
        )
        limit = cIn.getAdjustedEnd
        inclusive = true
        if (cIn.getAdjustedStart >= cIn.getAdjustedEnd && start > 0) done = true
      case other =>
        decompressor = CodecPool.getDecompressor(other)
        stream = other.createInputStream(fileIn, decompressor)
        scanner = new DblpRecordScanner(stream, 0L, None, maxBytes, Long.MinValue, maxMarkup)
        limit = Long.MaxValue
        inclusive = true
    }
  }

  override def nextKeyValue(): Boolean =
    if (done) false
    else
      scanner.next(limit, inclusive) match {
        case None =>
          done = true
          false
        case Some(frame) =>
          key.set(frame.ownerPosition)
          val text = new String(frame.bytes, charset)
          val tagged = frame.markup match {
            case Some(kind) => DblpFrameMarks.Markup + kind + ":" + text
            case None       =>
              frame.oversizeBytes match {
                case Some(total) => DblpFrameMarks.Oversize + total + ":" + text
                case None => if (frame.terminated) text else DblpFrameMarks.Unterminated + text
              }
          }
          value.set(tagged)
          true
      }

  override def getCurrentKey: LongWritable = key
  override def getCurrentValue: Text = value

  override def getProgress: Float =
    if (done || end <= start) 1.0f
    else
      math
        .min(1.0, math.max(0.0, (scanner.currentPosition - start).toDouble / (end - start)))
        .toFloat

  override def close(): Unit = {
    if (stream != null) stream.close()
    if (decompressor != null) CodecPool.returnDecompressor(decompressor)
  }
}
