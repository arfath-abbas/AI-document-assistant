-- Milestone 4: every document belongs to one user, and the database itself makes sure a
-- user's requests can only touch that user's rows (row-level security, RLS).

-- The owner is the Keycloak user id (the "sub" claim of the login token).
ALTER TABLE documents ADD COLUMN owner_id text;
-- Documents uploaded before login existed belong to nobody, so no user can see them.
UPDATE documents SET owner_id = 'before-login' WHERE owner_id IS NULL;
ALTER TABLE documents ALTER COLUMN owner_id SET NOT NULL;
CREATE INDEX documents_owner_idx ON documents (owner_id, created_at DESC);

-- Copied onto each passage so search can filter (and RLS can check) without a join.
ALTER TABLE passages ADD COLUMN owner_id text;
UPDATE passages p SET owner_id = d.owner_id FROM documents d WHERE d.id = p.document_id;
ALTER TABLE passages ALTER COLUMN owner_id SET NOT NULL;

-- Requests from users run as this role (the app switches to it with SET ROLE for each
-- request's database connection). It can't log in, may only do what requests need, and
-- RLS applies to it. Background work and migrations run as the table owner, which RLS
-- doesn't restrict (no FORCE ROW LEVEL SECURITY), because they work across users.
-- Note: CREATE ROLE needs the CREATEROLE privilege; on a shared server an admin may have
-- to run this part once. Roles are server-wide, hence the project prefix.
DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'docassist_app') THEN
        CREATE ROLE docassist_app NOLOGIN;
    END IF;
END
$$;
GRANT docassist_app TO CURRENT_USER;
GRANT USAGE ON SCHEMA public TO docassist_app;
GRANT SELECT, INSERT, DELETE ON documents TO docassist_app;
GRANT SELECT ON passages TO docassist_app;
GRANT INSERT ON ingestion_jobs TO docassist_app;

-- Which user a connection acts for is in the setting app.user_id; unset means no rows.
ALTER TABLE documents ENABLE ROW LEVEL SECURITY;
ALTER TABLE passages ENABLE ROW LEVEL SECURITY;

CREATE POLICY documents_own_rows ON documents TO docassist_app
    USING (owner_id = current_setting('app.user_id', true))
    WITH CHECK (owner_id = current_setting('app.user_id', true));

CREATE POLICY passages_own_rows ON passages TO docassist_app
    USING (owner_id = current_setting('app.user_id', true));

CREATE INDEX passages_owner_idx ON passages (owner_id);
