ALTER TABLE import_city_history
    ADD COLUMN IF NOT EXISTS object_key TEXT UNIQUE;
