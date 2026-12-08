-- Rollback 029: remove the POS collection category.
DELETE FROM pp_gateway_categories WHERE code = 'POS';
