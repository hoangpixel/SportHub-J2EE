# Venue branch integration with develop - November 20, 2026

## Inputs and preservation

- Feature tip: 480b36a1d00954f7d3f9409c5760716e0d1b5124.
- Develop tip: a0f41e8c5b18947f983e78fced49108fb0fc4eb0.
- Integration uses a normal merge, not a rebase or history rewrite.
- Local, uncommitted booking files and build output were saved separately before
  integration. They are not part of the merge commit and must be restored after
  committing the merge. The safety stash is retained until restoration is checked.

## Conflict decisions

- Retain both Google authentication dependencies and the catalog test dependencies.
- Combine user repository methods for Google login, support and user management
  with venue staff lookup; retain each entity-graph declaration once.
- Preserve disabled/deleted-account JWT rejection and the broader authentication
  exception handling from develop.
- Retain both Google client configuration and venue geocoding configuration.
- Keep the feature branch's sidebar palette, fixed shared sidebar, catalog APIs,
  base availability, schedule, prices, real venue/sport directories and maps.
- Integrate develop's live support widget, shared current-profile/avatar handling,
  rank routes, Google sign-in and password setup for Google-only accounts.
- Combine expiration/malformed-token rejection with the feature branch's subject
  compatibility, owner checks and full admin permission behavior.
- Accept either password confirmation input name at the service boundary, but send
  the current backend contract: confirmPassword and an optional oldPassword.
- Keep the existing feature dist/index.html during conflict resolution; do not
  generate new tracked build assets. Dist was already tracked before this work.

## Regression checks on the integrated tracked source

- Backend: mvn.cmd -o test; 277 tests, 0 failures, 0 errors, 2 skipped.
  The two skipped cases are develop's opt-in RankHistorySeedMysqlTest methods,
  which require a separate MySQL instance on port 23316. They are not verified by
  the default test run.
- React: npm.cmd run test -- --reporter=dot; 51 tests across 16 files passed.
- Catalog/schedule Node tests: node --test with all src/**/*.test.mjs files;
  87 tests passed.
- Production build: npm.cmd run build with output under sporthub-api/target;
  passed. The existing large-bundle warning remains.
- New regression tests cover persistent sidebar structure across dashboard,
  schedule and venue navigation; full admin menu access; non-admin permission
  filtering; real venue/sport data and the public venue map on the home page.

No application database migration or data writes are required or performed by
this merge operation. Previous MySQL verification is not a substitute for testing
the merged application against a deployment's isolated/staging schema.
