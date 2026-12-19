# Email checkpoint staged manifest ? approval required

Target: feat/email-notifications -> origin/feat/email-notifications. Base HEAD and verified live remote: a0f41e8c5b18947f983e78fced49108fb0fc4eb0. No divergence at read-only ls-remote check; recheck immediately before any future push. Initial sandbox connection failed; approved read-only outside-sandbox check succeeded. No commit/push authorized yet.

## Scope

Staged **78 files**: 77 explicit reviewed paths below plus this manifest. Remaining **41 nonignored status paths**: 39 content/deferred paths plus 2 EOL-only historical migration status entries, including exactly 11 unstaged deletions. Ignored files are additional and not counted. Stage only these exact files, never directory/glob/all flags. Cached whitespace check and staged credential-pattern review PASS; no actual credential identified in scoped review. This is not a full-working-tree backup.

- `docs/database/sporthub.dbml`
- `sporthub-api/.env.example`
- `sporthub-api/pom.xml`
- `sporthub-api/src/main/java/com/sporthub/config/SecurityConfig.java`
- `sporthub-api/src/main/java/com/sporthub/config/WebSocketConfig.java`
- `sporthub-api/src/main/java/com/sporthub/entity/User.java`
- `sporthub-api/src/main/java/com/sporthub/repository/SupportMessageRepository.java`
- `sporthub-api/src/main/java/com/sporthub/security/CustomUserDetails.java`
- `sporthub-api/src/main/java/com/sporthub/security/CustomUserDetailsService.java`
- `sporthub-api/src/main/java/com/sporthub/security/JwtService.java`
- `sporthub-api/src/main/java/com/sporthub/security/WebSocketAuthInterceptor.java`
- `sporthub-api/src/main/java/com/sporthub/service/SupportService.java`
- `sporthub-api/src/main/java/com/sporthub/service/UserService.java`
- `sporthub-api/src/main/resources/application.properties`
- `sporthub-api/src/test/java/com/sporthub/security/WebSocketAuthInterceptorTest.java`
- `sporthub-api/src/test/java/com/sporthub/service/UserServiceTest.java`
- `sporthub-user/.env.example`
- `sporthub-user/src/services/authService.js`
- `sporthub-user/src/services/authService.test.js`
- `sporthub-user/src/user/components/ModernAuthSlider.jsx`
- `sporthub-user/src/user/components/ModernAuthSlider.test.jsx`
- `README.md`
- `docs/audits/email-cli-owner-readonly-instructions.md`
- `docs/audits/email-notifications-phase1-report.md`
- `docs/audits/email-notifications-phase2-5-report.md`
- `docs/audits/email-notifications-phase2-report.md`
- `docs/audits/email-notifications-schema-baseline-report.md`
- `docs/audits/email-notifications-stage-b-readiness-report.md`
- `docs/audits/email-notifications-stage-c-readiness-report.md`
- `docs/audits/email-password-reset-browser-qa-20261118.md`
- `docs/audits/email-password-reset-offline-hardening-20261118.md`
- `docs/audits/support-email-notifications-phase1-report.md`
- `docs/database/client-readiness/20261117_cli_3141_probe.sql`
- `docs/database/client-readiness/20261117_email_cli_readonly.sql`
- `docs/database/client-readiness/20261118_helper_identity_readonly.sql`
- `docs/database/client-readiness/20261118_operator_fence_a_readonly.sql`
- `docs/database/client-readiness/20261118_operator_fence_b_readonly.sql`
- `docs/database/client-readiness/Invoke-OwnerCli3141Probe.ps1`
- `docs/database/client-readiness/email-c2-cli-session-procedure.md`
- `docs/database/migrations/20261116_password_reset.sql`
- `docs/database/migrations/20261116_password_reset_README.md`
- `docs/database/migrations/20261116_password_reset_email_provenance.json`
- `docs/database/migrations/20261116_password_reset_email_review.diff`
- `docs/database/migrations/20261116_password_reset_postcheck_readonly.sql`
- `docs/database/migrations/20261116_password_reset_preflight_readonly.sql`
- `docs/plans/email-password-reset-mysql-acceptance-plan.md`
- `sporthub-api/src/main/java/com/sporthub/config/PasswordResetConfig.java`
- `sporthub-api/src/main/java/com/sporthub/config/SupportEmailConfig.java`
- `sporthub-api/src/main/java/com/sporthub/controller/PasswordResetController.java`
- `sporthub-api/src/main/java/com/sporthub/entity/PasswordResetChallenge.java`
- `sporthub-api/src/main/java/com/sporthub/entity/PasswordResetRateBucket.java`
- `sporthub-api/src/main/java/com/sporthub/event/SupportEmailNotificationEvent.java`
- `sporthub-api/src/main/java/com/sporthub/repository/PasswordResetChallengeRepository.java`
- `sporthub-api/src/main/java/com/sporthub/service/mail/MailDeliveryException.java`
- `sporthub-api/src/main/java/com/sporthub/service/mail/MailService.java`
- `sporthub-api/src/main/java/com/sporthub/service/mail/SmtpMailService.java`
- `sporthub-api/src/main/java/com/sporthub/service/password/PasswordResetCrypto.java`
- `sporthub-api/src/main/java/com/sporthub/service/password/PasswordResetFault.java`
- `sporthub-api/src/main/java/com/sporthub/service/password/PasswordResetService.java`
- `sporthub-api/src/main/java/com/sporthub/service/supportmail/SupportEmailDeduplicator.java`
- `sporthub-api/src/main/java/com/sporthub/service/supportmail/SupportEmailNotificationListener.java`
- `sporthub-api/src/main/java/com/sporthub/service/supportmail/SupportEmailRecipientResolver.java`
- `sporthub-api/src/main/java/com/sporthub/service/supportmail/SupportEmailTemplate.java`
- `sporthub-api/src/test/java/com/sporthub/MailDotenvBootstrapTest.java`
- `sporthub-api/src/test/java/com/sporthub/security/PasswordResetHttpTest.java`
- `sporthub-api/src/test/java/com/sporthub/service/PasswordResetDisabledTest.java`
- `sporthub-api/src/test/java/com/sporthub/service/PasswordResetIntegrationTest.java`
- `sporthub-api/src/test/java/com/sporthub/service/PasswordResetMigrationTest.java`
- `sporthub-api/src/test/java/com/sporthub/service/SupportEmailIntegrationTest.java`
- `sporthub-api/src/test/java/com/sporthub/service/SupportEmailSafetyTest.java`
- `sporthub-api/src/test/java/com/sporthub/service/mail/MailConfigurationTest.java`
- `sporthub-api/src/test/java/com/sporthub/service/mail/SmtpMailServiceTest.java`
- `sporthub-api/src/test/java/com/sporthub/service/mail/SmtpMailSmokeTest.java`
- `sporthub-user/scripts/forgot-password-browser-qa-entry.jsx`
- `sporthub-user/scripts/forgot-password-browser-qa.mjs`
- `sporthub-user/src/components/auth/ForgotPassword.jsx`
- `sporthub-user/src/components/auth/ForgotPassword.test.jsx`
- `docs/audits/email-notifications-staged-manifest-20261118.md`

## Deferred / not preserved on remote by this checkpoint

- `docs/database/migrations/20261104_google_password_nullable.sql` (EOL-only status)
- `docs/database/migrations/20261104_google_support.sql` (EOL-only status)

- `docs/audits/hoang-integration-contracts.md`
- `docs/audits/hoang-j2ee-final-audit.md`
- `docs/audits/hoang-j2ee-review-round-2.md`
- `docs/audits/hoang-match-history-fk-fix.md`
- `docs/audits/hoang-rank-ui-redesign.md`
- `docs/audits/hoang-ui-and-sql-seed-audit.md`
- `docs/database/dev-seeds/README.md`
- `docs/database/dev-seeds/sporthub-rank-history-cleanup.sql`
- `docs/database/dev-seeds/sporthub-rank-history-seed.sql`
- `docs/database/migrations/20261110_hoang_match_participant_fks.sql`
- `docs/database/migrations/20261110_hoang_rank_match.sql`
- `docs/audits/email-notifications-prepush-audit-20261118.md`
- `docs/audits/evidence/email-c2-controller-readiness-20261117.json`
- `docs/audits/evidence/email-c2-owner-manual-rehearsal-review-20261118.json`
- `docs/audits/evidence/email-c2-two-cli-launch-readiness-20261118.json`
- `docs/audits/evidence/email-cli-auto-probe-20261117.json`
- `docs/audits/evidence/email-cli-owner-direct-probe-review-20261118.json`
- `docs/audits/evidence/email-cli-owner-review-20261117.json`
- `docs/audits/evidence/email-cli-readiness-20261117.json`
- `docs/audits/evidence/email-stage-a-import-20261116.json`
- `docs/audits/evidence/email-stage-b-export-20261117.json`
- `docs/audits/evidence/email-stage-b-readiness-20261116.json`
- `docs/audits/evidence/email-stage-b2-restore-20261117.json`
- `docs/audits/evidence/email-stage-b2-resume-acceptance-20261117.json`
- `docs/audits/evidence/email-stage-c1-readiness-20261117.json`
- `docs/audits/evidence/email-stage-c2-preflight-blocked-20261117.json`
- `docs/database/backups/20261116_email_stage_b_backup_manifest.template.json`
- `docs/database/backups/20261116_email_stage_b_restore_guard.template.sql`
- `docs/database/backups/20261116_email_stage_b_restore_postcheck_readonly.sql`
- `docs/database/backups/20261116_email_stage_b_source_preflight_readonly.sql`
- `docs/database/backups/20261117_email_stage_b_restore.body.reviewed.sql`
- `docs/database/backups/20261117_email_stage_b_restore.execution.reviewed.sql`
- `docs/database/backups/20261117_email_stage_b_restore.provenance.json`
- `docs/database/baselines/20261116_email_core_stage_a_postimport_readonly.sql`
- `docs/database/baselines/20261116_email_core_stage_a_preflight_readonly.sql`
- `docs/database/baselines/20261116_email_core_structure.inventory.json`
- `docs/database/baselines/20261116_email_core_structure.reviewed.sql`
- `sporthub-api/scripts/email-c2-input-controller.cjs`
- `sporthub-api/scripts/email-c2-input-controller.test.cjs`

The 11 deletions stay local; their HEAD versions remain in the prospective commit. Two historical Support migration status-M entries have no content diff after Git EOL normalization and are not staged. They remain available from HEAD for SupportMigrationTest. Existing Rank/History migrations likewise remain in remote HEAD: the local deleted state is NOT backed up by this checkpoint.

Ignored .audit-local, real env, browser profiles/screenshots, raw SQL/session output, Maven/Vitest logs, target jars/Surefire and node_modules are not staged. Backups/baselines/metadata snapshots are deferred for privacy review. The C2 controller pair is deliberately deferred together: its Node tests require an excluded evidence JSON; normal Maven/frontend sources do not import it. Historical documents may reference deferred evidence/tooling: those references are not remote evidence and do not grant C2 execution. Prepush audit remains local for encoding cleanup (existing question-mark replacement characters); not silently repaired or staged.

## Review / security

All candidate paths were enumerated and content read by scoped review/scanner, with source implementations reviewed in preceding development turns and tracked integration diffs rechecked now. No actual credential identified in selected files. Literal-review hits were runtime variable references, generation instructions, sample placeholders and explicitly synthetic test keys/passwords, not real env values. No private-key/provider-token/real JWT/Azure account-key pattern detected. This is scoped review, not a guarantee about all repository history or ignored files; actual .env/credential cache was not read. Example flags remain false. Source datasource lines unchanged. Canonical migration checksum remains 0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45.

DBML explicitly reviewed: only users.id bigint/credential_version, the two Password Reset tables/checks/indexes and FK were added, matching existing migration/JPA review. No Rank Season schema is copied from feat/rank-seasons; that branch remains separate. No historical Rank/Support logic changes are included. README receives only a current handoff notice clarifying newer Support status and omitted evidence; application code is not edited in this Git task.

Latest tests are historical evidence, not rerun here: backend 245 PASS +3 SKIPPED; frontend 66 PASS/build PASS; browser mock 32 PASS. This source checkpoint contains required application classes, test sources, canonical migration/static-H2 test dependency, build descriptors and QA entry. It does not bootstrap a fresh live MySQL schema: private core baseline/receipts and C2 acceptance remain outside scope. Two feature flags stay false.

## Proposed single commit

`wip(email): checkpoint mail, password reset and support notifications`

Owner must approve this exact staged manifest before commit/push. Revalidate cached diff/check, no deletion/secret paths, staged content hashes and live remote HEAD immediately before committing. After approval: one normal commit and push to the stated branch only; no merge/rebase/force. On remote movement or staged drift STOP. Verify remote SHA equals local new SHA afterward and inspect remote tree against this list. Remaining local paths/evidence are not a full-worktree backup; preserve workspace separately, do not clean/reset based on checkpoint.
