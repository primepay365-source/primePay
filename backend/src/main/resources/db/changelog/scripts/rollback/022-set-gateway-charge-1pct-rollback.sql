-- Rollback of 022: restore the previous 2% gateway charge.
UPDATE pp_gateway_categories SET charge_percent = 2.000000;
