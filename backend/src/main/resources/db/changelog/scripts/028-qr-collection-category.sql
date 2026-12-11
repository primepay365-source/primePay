-- 028: QR collection (a pay-in channel). Reuses the gateway-category model for the QR charge % and limits.
-- The QR category is used by the /qr flow only; the Add funds screen filters it out.
INSERT INTO pp_gateway_categories (code, name, min_amount, max_amount, charge_percent, enabled)
VALUES ('QR', 'QR collection', 1, 100000, 0.750000, TRUE);
