-- 029: POS (card machine) collection channel. Reuses the gateway-category model for the POS charge % and limits.
-- Used by the /pos flow only; filtered out of the Add funds category list.
INSERT INTO pp_gateway_categories (code, name, min_amount, max_amount, charge_percent, enabled)
VALUES ('POS', 'POS (card machine)', 1, 200000, 1.500000, TRUE);
