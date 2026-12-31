-- Milestone 7: free-tier limits and clean-up of inactive users.

-- Questions answered per user per day (UTC). Row-level security like documents: a user's
-- requests only see and change their own row.
CREATE TABLE question_usage (
    day       date    NOT NULL,
    owner_id  text    NOT NULL,
    questions integer NOT NULL CHECK (questions >= 0),
    PRIMARY KEY (day, owner_id)
);
CREATE INDEX question_usage_owner_idx ON question_usage (owner_id);
ALTER TABLE question_usage ENABLE ROW LEVEL SECURITY;
CREATE POLICY question_usage_own_rows ON question_usage TO docassist_app
    USING (owner_id = current_setting('app.user_id', true))
    WITH CHECK (owner_id = current_setting('app.user_id', true));
GRANT SELECT, INSERT, UPDATE ON question_usage TO docassist_app;

-- Questions answered per day by everyone together, kept below the free model quotas. Only a
-- count, so no row-level security: every request has to read and increase the same row.
CREATE TABLE daily_usage (
    day       date PRIMARY KEY,
    questions integer NOT NULL CHECK (questions >= 0)
);
GRANT SELECT, INSERT, UPDATE ON daily_usage TO docassist_app;

-- When each user last used the app, so documents of users gone for a long time can be deleted.
CREATE TABLE user_activity (
    owner_id     text PRIMARY KEY,
    last_seen_at timestamptz NOT NULL
);
ALTER TABLE user_activity ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_activity_own_row ON user_activity TO docassist_app
    USING (owner_id = current_setting('app.user_id', true))
    WITH CHECK (owner_id = current_setting('app.user_id', true));
GRANT SELECT, INSERT, UPDATE ON user_activity TO docassist_app;

-- Everyone with documents today counts as active now, so nothing is deleted the day this ships.
INSERT INTO user_activity (owner_id, last_seen_at)
SELECT DISTINCT owner_id, now() FROM documents;
