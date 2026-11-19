package org.scholarchain.entityresolution.config

import org.scholarchain.core.ConfigLoader

import scala.util.control.NonFatal

/** The entity-resolution and adjudication settings, read from core's layered configuration
  * (defaults, the versioned file, then the environment). Only the keys this module needs are read,
  * so an unrelated required key (a bucket name, a store endpoint) that is not set does not stop a
  * local run. Nothing is defaulted here: every value comes from core's configuration.
  *
  * @param policyVersion
  *   `scholarchain.entityResolution.policyVersion`; must equal the policy file's version
  * @param acceptThreshold
  *   `scholarchain.entityResolution.acceptThreshold`; must equal the policy file's value
  * @param rejectThreshold
  *   `scholarchain.entityResolution.rejectThreshold`; must equal the policy file's value
  * @param maxAdjudicationsPerRun
  *   `scholarchain.entityResolution.maxAdjudicationsPerRun`
  * @param promptVersion
  *   `scholarchain.entityResolution.promptVersion` (the file under `adjudication/`)
  * @param adjudicationModel
  *   `scholarchain.llm.adjudicationModel`; the older duplicate key `adjudicationModelId` was
  *   removed from core in Part B (P5-9)
  * @param adjudicationEffort
  *   `scholarchain.llm.adjudicationEffort`
  * @param maxTokensPerRun
  *   `scholarchain.llm.maxTokensPerRun`
  * @param maxOutputTokens
  *   `scholarchain.llm.maxOutputTokens`, the per-call output cap
  * @param maxFamilyNameKeysPerIdGroup
  *   `scholarchain.entityResolution.maxFamilyNameKeysPerIdGroup` (P5-6): an ORCID or OpenAlex
  *   author exact group that spans more distinct family-name keys is not trusted
  */
final case class ErSettings(
    policyVersion: String,
    acceptThreshold: Double,
    rejectThreshold: Double,
    maxAdjudicationsPerRun: Int,
    promptVersion: String,
    adjudicationModel: String,
    adjudicationEffort: String,
    maxTokensPerRun: Long,
    maxOutputTokens: Int,
    maxFamilyNameKeysPerIdGroup: Int
)

object ErSettings {

  private val AllowedEfforts: List[String] = List("low", "medium", "high")

  /** Loads and validates the settings. `env` is the process environment (or a test map); only
    * `SCHOLARCHAIN_*` variables are read by core's loader.
    */
  def fromEnv(env: Map[String, String]): Either[List[String], ErSettings] =
    try {
      val c = ConfigLoader.resolve(
        ConfigLoader.classpathDefaults(),
        ConfigLoader.classpathVersioned(),
        env
      )
      val er = "scholarchain.entityResolution."
      val llm = "scholarchain.llm."
      validate(
        ErSettings(
          c.getString(er + "policyVersion"),
          c.getDouble(er + "acceptThreshold"),
          c.getDouble(er + "rejectThreshold"),
          c.getInt(er + "maxAdjudicationsPerRun"),
          c.getString(er + "promptVersion"),
          c.getString(llm + "adjudicationModel"),
          c.getString(llm + "adjudicationEffort"),
          c.getLong(llm + "maxTokensPerRun"),
          c.getInt(llm + "maxOutputTokens"),
          c.getInt(er + "maxFamilyNameKeysPerIdGroup")
        )
      )
    } catch {
      case NonFatal(e) => Left(List("configuration error: " + e.getMessage))
    }

  def validate(s: ErSettings): Either[List[String], ErSettings] = {
    val errs = List(
      if (s.policyVersion.trim.nonEmpty) Nil else List("entityResolution.policyVersion is blank"),
      if (s.acceptThreshold >= 0.0 && s.acceptThreshold <= 1.0) Nil
      else List("entityResolution.acceptThreshold must be within [0, 1]"),
      if (s.rejectThreshold >= 0.0 && s.rejectThreshold <= 1.0) Nil
      else List("entityResolution.rejectThreshold must be within [0, 1]"),
      if (s.rejectThreshold < s.acceptThreshold) Nil
      else List("entityResolution.rejectThreshold must be below acceptThreshold"),
      if (s.maxAdjudicationsPerRun >= 0) Nil
      else List("entityResolution.maxAdjudicationsPerRun must be >= 0"),
      if (s.promptVersion.trim.nonEmpty) Nil else List("entityResolution.promptVersion is blank"),
      if (s.adjudicationModel.trim.nonEmpty) Nil else List("llm.adjudicationModel is blank"),
      if (AllowedEfforts.contains(s.adjudicationEffort)) Nil
      else List("llm.adjudicationEffort must be one of " + AllowedEfforts.mkString(", ")),
      if (s.maxTokensPerRun > 0) Nil else List("llm.maxTokensPerRun must be > 0"),
      if (s.maxOutputTokens > 0) Nil else List("llm.maxOutputTokens must be > 0"),
      if (s.maxFamilyNameKeysPerIdGroup >= 1) Nil
      else List("entityResolution.maxFamilyNameKeysPerIdGroup must be >= 1")
    ).flatten
    if (errs.isEmpty) Right(s) else Left(errs)
  }
}
