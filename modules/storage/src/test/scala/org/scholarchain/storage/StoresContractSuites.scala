package org.scholarchain.storage

import munit.Tag

import java.nio.file.Files

/** The contract over the in-memory fakes. Runs in `sbt check`. */
class InMemoryStoresContractSuite extends StoresContract {
  def newHarness(): StoreHarness = FakeStoreHarness.inMemory()
}

/** The contract over the file-backed fakes that `LoadMain --fake <dir>` will use. Runs in
  * `sbt check`.
  */
class FileBackedStoresContractSuite extends StoresContract {
  def newHarness(): StoreHarness =
    FakeStoreHarness.fileBacked(Files.createTempDirectory("storage-contract-"))
}

/** The contract over the AWS adapters (phase-07 L13). Excluded from `sbt check` by the tag
  * `AwsIntegration`, and skipped at run time unless both `SCHOLARCHAIN_AWS_IT=1` and `AWS_PROFILE`
  * are set. Bounded: a few items per store, IDs starting with `it-`, and the harness removes only
  * its own `it-` items. The human runs it with `sbt storageAwsIt`.
  */
class AwsStoresContractSuite extends StoresContract {
  override def munitIgnore: Boolean = !AwsStoreHarness.enabled

  override def munitTestTransforms: List[TestTransform] =
    super.munitTestTransforms :+ new TestTransform(
      "AwsIntegration tag",
      t => t.withTags(t.tags + Tag("AwsIntegration"))
    )

  // Built per test, and only when enabled, so a skipped suite never needs AWS or configuration.
  def newHarness(): StoreHarness =
    new AwsStoreHarness(
      org.scholarchain.core.ConfigLoader.loadFromProcessEnvironment()
    )
}
