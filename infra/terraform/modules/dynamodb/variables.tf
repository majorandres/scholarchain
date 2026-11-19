variable "name_prefix" {
  description = "Table name prefix."
  type        = string
}

variable "deletion_protection" {
  description = "Deletion protection on every table. False for the ephemeral course environment (scripts/cleanup.sh must be able to remove them); true for a persistent environment."
  type        = bool
  default     = false
}

variable "tables" {
  description = <<-EOT
    DynamoDB tables, keyed by logical name. All use on-demand (PAY_PER_REQUEST) billing: the
    workload is uncertain and low-volume, so on-demand avoids paying for idle provisioned capacity.
    Phase 7 (storage) may change keys and indexes by changing this value, not the module.
    attributes lists every attribute used as a table or index key (S, N or B).
  EOT
  type = map(object({
    hash_key      = string
    range_key     = optional(string)
    attributes    = map(string)
    ttl_attribute = optional(string)
    pitr          = optional(bool, false)
    gsis = optional(list(object({
      name      = string
      hash_key  = string
      range_key = optional(string)
    })), [])
  }))

  # Assumed shapes from the spec's DynamoDB list. Authoritative keys come from Phase 7.
  default = {
    RunLedger = {
      hash_key   = "run_id"
      range_key  = "stage"
      attributes = { run_id = "S", stage = "S" }
      pitr       = true
    }
    EntityLinkCache = {
      hash_key   = "mention_key"
      attributes = { mention_key = "S" }
    }
    QuerySession = {
      hash_key      = "session_id"
      attributes    = { session_id = "S" }
      ttl_attribute = "expires_at"
    }
    EvidenceBundle = {
      hash_key   = "query_id"
      range_key  = "bundle_id"
      attributes = { query_id = "S", bundle_id = "S" }
      pitr       = true
    }
    ArtifactRegistry = {
      hash_key   = "artifact_id"
      range_key  = "version"
      attributes = { artifact_id = "S", version = "S", run_id = "S" }
      pitr       = true
      gsis       = [{ name = "by-run", hash_key = "run_id", range_key = "artifact_id" }]
    }
  }
}
