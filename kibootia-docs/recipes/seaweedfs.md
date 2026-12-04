# Self-host object storage with SeaweedFS

- **Type:** recipe
- **Module:** files
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** planned. Documented, not verified: the files tests run against RustFS only.

## Problem

The reference deployment runs RustFS. An application may prefer SeaweedFS as its self-hosted S3-compatible store, for example to spread files over several disks or servers.

## When to use it, and when not to

Prefer a managed S3-compatible store when you can. Use SeaweedFS when files must stay on your own machines and you are ready to operate it.

## Prerequisites and compatibility

Kibootia needs only the S3 operations of [ADR 0029](../decisions/0029-s3-object-storage-contract.md). Choose a current SeaweedFS release and check it with the files tests before relying on it.

## Steps

1. Replace the `rustfs` service in `deploy/compose.production.yaml` with SeaweedFS's S3 gateway on the internal network, with an identity whose key and secret are the values of `secrets/KIBOOTIA_FILES_ACCESS_KEY` and `secrets/KIBOOTIA_FILES_SECRET_KEY`.
2. Set `KIBOOTIA_FILES_ENDPOINT` of the backend to its address.
3. Create the bucket Kibootia is configured with, or let the backend create it where that is allowed ([application configuration](../operations/configuration/application-configuration.md)).
4. Update `deploy/backup.sh` and `restore.sh`, which copy the `rustfs_data` volume.

## Configuration and secrets

`KIBOOTIA_FILES_ENDPOINT`, `KIBOOTIA_FILES_ACCESS_KEY`, `KIBOOTIA_FILES_SECRET_KEY`.

## Security

Publish no port of the store. Browsers never talk to it: files are streamed through the backend.

## Testing and verification

Point the backend's files tests at a SeaweedFS container in place of RustFS, then upload, view, replace and remove a photo in the running application.

## Observability

`kibootia_storage_errors_total` counts failed calls.

## Removing or replacing it

Copy the objects to the new store with any S3 tool, then change the endpoint.

## Related documents

[ADR 0029](../decisions/0029-s3-object-storage-contract.md), [disable files](disable-files.md).
