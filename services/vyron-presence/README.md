# Vyron Presence Worker

Cloudflare Worker used by Vyron Client to share player presence and cosmetic state between clients.

## GitHub Actions deployment

The `Deploy Vyron Presence` workflow verifies the Worker tests and deploys the service when files under this directory change on the release branch.

Repository Actions secrets required:

- `CF_API_TOKEN`: Cloudflare API token scoped to the Worker account, with Workers Scripts Edit and Account Settings Read.
- `CF_ACCOUNT_ID`: Cloudflare account ID that owns the Worker.

The secrets must stay in GitHub Actions and must never be committed to this repository.

## Local verification

From this directory, run:

```sh
node --test test/worker.test.mjs
```
