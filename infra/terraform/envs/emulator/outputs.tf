output "account_id" {
  description = "Must be 000000000000 (the emulator)."
  value       = local.account_id
}

output "bucket_names" {
  value = module.data_lake.bucket_names
}

output "dynamodb_table_names" {
  value = module.dynamodb.table_names
}

output "queue_urls" {
  value = module.messaging.queue_urls
}
