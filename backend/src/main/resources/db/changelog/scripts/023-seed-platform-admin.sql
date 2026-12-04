-- 023: Platform Admin bootstrap (PostgreSQL).
-- Username, email, mobile and the BCrypt password hash are supplied as Liquibase parameters from secure
-- server-side configuration (env vars ADMIN_USERNAME / ADMIN_EMAIL / ADMIN_MOBILE / ADMIN_PASSWORD_BCRYPT)
-- and are NEVER hard-coded here. When the parameters are empty (e.g. automated tests) the inserts no-op,
-- so this change set is safe to run in every environment. Password is stored only as a BCrypt hash.

INSERT INTO agent_account (account_code, display_name, role, active, status, email, mobile, created_at)
SELECT 'PP-ADMIN-001', 'Platform Admin', 'ADMIN', TRUE, 'ACTIVE', '${adminEmail}', '${adminMobile}', CURRENT_TIMESTAMP
WHERE '${adminUsername}' <> ''
  AND NOT EXISTS (SELECT 1 FROM agent_account WHERE account_code = 'PP-ADMIN-001');

INSERT INTO account_user (username, password_hash, account_id, active, failed_attempts, password_changed_at)
SELECT '${adminUsername}', '${adminPasswordBcrypt}', a.id, TRUE, 0, CURRENT_TIMESTAMP
FROM agent_account a
WHERE a.account_code = 'PP-ADMIN-001'
  AND '${adminUsername}' <> ''
  AND '${adminPasswordBcrypt}' <> ''
  AND NOT EXISTS (SELECT 1 FROM account_user WHERE username = '${adminUsername}');
