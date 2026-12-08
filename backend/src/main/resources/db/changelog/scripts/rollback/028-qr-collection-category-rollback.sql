-- Rollback 028: remove the QR collection category.
DELETE FROM pp_gateway_categories WHERE code = 'QR';
