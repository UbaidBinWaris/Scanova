# Policy `scanova-backup` — the AppRole used by infra/scripts/backup.sh.
#
# May save a snapshot of the vault and nothing else: it reads no key and changes
# nothing. A snapshot is encrypted by the unseal key, which is not in it.

path "sys/storage/raft/snapshot" {
  capabilities = ["read"]
}

path "auth/token/revoke-self" { capabilities = ["update"] }
