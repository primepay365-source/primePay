-- 022: Approved commission model — the payment gateway charge is 1% for every category.
-- With 1% gateway and 0.5% to each level above, a retailer keeps 97% of the transaction.
UPDATE pp_gateway_categories SET charge_percent = 1.000000;
