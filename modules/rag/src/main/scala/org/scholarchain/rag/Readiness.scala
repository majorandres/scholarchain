package org.scholarchain.rag

import org.scholarchain.core.{EmbeddingProvider, LlmProvider, ScholarChainConfig}

import java.nio.file.Path

/** One reason the runtime is not ready: a stable `code` and the `subjects` it concerns, which are
  * file names under `prompts` or environment variable NAMES. Never a value, never a host path.
  */
final case class ReadinessProblem(code: String, subjects: List[String])

/** The startup checks `/readyz` makes for the runtime workflow (Phase 10, P1, P6). Pure functions:
  * the only I/O is reading the prompt files, and an environment variable is checked for presence,
  * never read into a result, a log or a message.
  *
  * Reason codes ([[ReasonCodes]]):
  *   - `PROMPTS_MISSING`: one or more of the five prompt and schema files is not under `prompts`
  *     (the subjects are those files);
  *   - `PROMPTS_INVALID`: a file is there but unusable, its declared version differs from its file
  *     name or it does not parse (the subject is that file);
  *   - `ANTHROPIC_KEY_MISSING`: `llm.provider` is `anthropic` and `ANTHROPIC_API_KEY` is not set or
  *     empty;
  *   - `VOYAGE_KEY_MISSING`: the semantic stage embeds the question with Voyage
  *     (`embedding.provider` is `voyage`) and `VOYAGE_API_KEY` is not set or empty.
  *
  * The `bedrock` provider has no key variable: its credentials are the AWS role of the task, so it
  * adds no key problem. Whether that role works is a runtime fact, not a startup check.
  */
object Readiness {

  val AnthropicKey: String = AnthropicLlm.KeyVariable
  val VoyageKey: String = EmbedMain.KeyVariable

  val ReasonCodes: List[String] =
    List("PROMPTS_MISSING", "PROMPTS_INVALID", "ANTHROPIC_KEY_MISSING", "VOYAGE_KEY_MISSING")

  /** The same presence test as `AskMain`: set and not empty. The value is never returned. */
  def isSet(env: Map[String, String], name: String): Boolean =
    env.get(name).exists(_.nonEmpty)

  /** The environment variable names the configured providers need, in the order they are checked.
    */
  def requiredVariables(cfg: ScholarChainConfig): List[String] =
    (if (cfg.llm.provider == LlmProvider.AnthropicLlm) List(AnthropicKey) else Nil) ++
      (if (cfg.embedding.provider == EmbeddingProvider.VoyageEmbedding) List(VoyageKey) else Nil)

  /** One problem per required variable that is not set or is empty. */
  def keyProblems(cfg: ScholarChainConfig, env: Map[String, String]): List[ReadinessProblem] =
    requiredVariables(cfg).filterNot(isSet(env, _)).map {
      case AnthropicKey => ReadinessProblem("ANTHROPIC_KEY_MISSING", List(AnthropicKey))
      case other        => ReadinessProblem("VOYAGE_KEY_MISSING", List(other))
    }

  /** The problems of the five prompt files under `promptsRoot` (the `prompts` directory): none when
    * they all load.
    */
  def promptProblems(promptsRoot: Path): List[ReadinessProblem] =
    PromptAssets.tryLoad(promptsRoot) match {
      case Right(_)                             => Nil
      case Left(PromptAssetError.Missing(fs))   => List(ReadinessProblem("PROMPTS_MISSING", fs))
      case Left(PromptAssetError.Invalid(f, _)) =>
        List(ReadinessProblem("PROMPTS_INVALID", List(f)))
    }
}
