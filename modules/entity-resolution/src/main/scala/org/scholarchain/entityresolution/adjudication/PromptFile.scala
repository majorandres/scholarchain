package org.scholarchain.entityresolution.adjudication

/** The versioned system prompt: the resource `adjudication/<version>` (for example `prompt-v1`) in
  * this module. The prompt version is `entityResolution.promptVersion`.
  */
object PromptFile {

  def resourceName(version: String): String = "adjudication/" + version

  def load(version: String): String = {
    require(version.matches("^[A-Za-z0-9._-]+$"), "bad prompt version: " + version)
    val in = getClass.getClassLoader.getResourceAsStream(resourceName(version))
    if (in == null)
      throw new IllegalStateException("prompt file " + resourceName(version) + " not found")
    try new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
    finally in.close()
  }

  /** SHA-256 of the prompt text, recorded in reports so a silent edit is visible. */
  def sha256(version: String): String = Canonical.sha256(load(version))
}
