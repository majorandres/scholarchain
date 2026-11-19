package org.scholarchain.entityresolution

import org.scholarchain.entityresolution.adjudication.{
  AdjudicationClient,
  ClientError,
  ClientReply,
  ClientRequest
}

/** A scripted client: returns the next reply, or fails. It records every request. No network. */
final class FakeClient(private var replies: List[Either[ClientError, ClientReply]])
    extends AdjudicationClient {

  var requests: List[ClientRequest] = Nil

  def calls: Int = requests.size

  def complete(request: ClientRequest): ClientReply = {
    requests = requests :+ request
    replies match {
      case Nil          => throw new ClientError("no scripted reply left")
      case head :: tail =>
        replies = tail
        head match {
          case Left(e)  => throw e
          case Right(r) => r
        }
    }
  }
}

object FakeClient {

  def always(reply: ClientReply, n: Int): FakeClient = new FakeClient(List.fill(n)(Right(reply)))
}
