-- An explicitly emptied list must stay empty even if the catalog files exist on disk.
ALTER TABLE mdm_jdbc_driver ADD COLUMN auto_libraries boolean NOT NULL DEFAULT false;
UPDATE mdm_jdbc_driver SET auto_libraries=true WHERE preset AND jars='';
