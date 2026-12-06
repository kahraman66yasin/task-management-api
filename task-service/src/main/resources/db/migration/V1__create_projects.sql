-- Projects group tasks. The constraints duplicate the API validation on purpose:
-- the database is the last line of defence, whatever code path writes to it.
CREATE TABLE projects (
    id               uuid         PRIMARY KEY,
    project_key      varchar(10)  NOT NULL,
    name             varchar(100) NOT NULL,
    description      text,
    next_task_number integer      NOT NULL DEFAULT 1,
    created_at       timestamptz  NOT NULL,
    updated_at       timestamptz  NOT NULL,
    version          bigint       NOT NULL DEFAULT 0,

    CONSTRAINT uk_projects_project_key UNIQUE (project_key),
    CONSTRAINT ck_projects_project_key_format CHECK (project_key ~ '^[A-Z]{2,10}$'),
    CONSTRAINT ck_projects_next_task_number_positive CHECK (next_task_number > 0)
);
