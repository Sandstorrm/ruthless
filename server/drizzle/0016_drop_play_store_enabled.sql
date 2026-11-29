-- The Play Store switch is gone: the Play Store is an ordinary app in the lists now. The strict policy validation would reject the old field on the next save.
UPDATE `policies` SET `doc` = json_remove(`doc`, '$.playStoreEnabled') WHERE json_type(`doc`, '$.playStoreEnabled') IS NOT NULL;
