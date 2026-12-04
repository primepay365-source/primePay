-- Rollback for 023: remove the seeded Platform Admin login and account.
DELETE FROM account_user WHERE username = '${adminUsername}' AND '${adminUsername}' <> '';
DELETE FROM agent_account WHERE account_code = 'PP-ADMIN-001';
