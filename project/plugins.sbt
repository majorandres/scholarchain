// Plugin versions are the one place outside project/Dependencies.scala that carries versions.
// plugins.sbt configures the meta-build, which has to resolve these plugins before it can
// compile project/Dependencies.scala, so the ledger is not visible here (decision C).
// Both versions are exact pins. See project/Dependencies.scala for the full ledger.
addSbtPlugin("org.scalameta" % "sbt-scalafmt" % "2.6.2")
addSbtPlugin("com.eed3si9n" % "sbt-assembly" % "2.5.0")
