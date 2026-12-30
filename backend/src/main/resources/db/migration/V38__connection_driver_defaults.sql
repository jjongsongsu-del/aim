-- Keep each connection independent of the shared driver definition.
ALTER TABLE mdm_db_connection ADD COLUMN vendor text, ADD COLUMN url_template text;
UPDATE mdm_db_connection c
SET vendor = d.vendor, url_template = d.template
FROM mdm_jdbc_driver d WHERE d.id = c.driver_id;
ALTER TABLE mdm_db_connection ALTER COLUMN vendor SET NOT NULL, ALTER COLUMN url_template SET NOT NULL;
