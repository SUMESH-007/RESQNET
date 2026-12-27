-- Arena Pro pricing: ₹250/month recurring, ₹1,999/year.
--
-- Supersedes the values written by 0003_play_billing.sql:
--   * monthly list price  ₹500  -> ₹250 recurring
--   * the "₹250 first month, then ₹500" introductory offer is removed (disabled)
--   * yearly stays at ₹1,999
--
-- The introductory offer is switched off by setting its price and duration to 0.
-- Worker/billing.ts only surfaces an intro offer when the configured price is > 0,
-- the duration is > 0 and the intro price is cheaper than the regular price, so
-- these zeros hide it everywhere (list price, badge and copy). If an intro offer is
-- ever wanted again it must be configured deliberately both here and as a matching
-- offer on the base plan in Google Play Console.

-- plans table: name/price joined for entitlement display.
UPDATE plans SET price_inr = 250 WHERE id = 'pro';
UPDATE plans SET price_inr = 1999 WHERE id = 'pro_yearly';

-- app_config: the values the /billing endpoint actually reads.
UPDATE app_config SET value = '250', description = 'Arena Pro monthly price in INR (recurring)'
 WHERE key = 'plan.pro_price_inr';

UPDATE app_config SET value = '1999', description = 'Arena Pro yearly price in INR'
 WHERE key = 'plan.pro_yearly_price_inr';

UPDATE app_config SET value = '0', description = 'Introductory price in INR (0 = no intro offer)'
 WHERE key = 'plan.pro_intro_price_inr';

UPDATE app_config SET value = '0', description = 'Months covered by the introductory offer (0 = disabled)'
 WHERE key = 'play.intro_offer_months';
