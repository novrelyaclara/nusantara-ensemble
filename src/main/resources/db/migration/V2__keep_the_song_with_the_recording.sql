-- Uploaded songs disappear after a day. A recording must still play after that.
-- Null for older recordings, which are all of songs that come with the app.
alter table performance add column song jsonb;
