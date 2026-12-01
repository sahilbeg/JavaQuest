-- Every coding hint the learner opens, so the helper can replay them and give each task its own hints.
-- Only adds a table. Hints opened before it stay counted in topic_progress.hints_used.
CREATE TABLE hint_log (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    topic_id    VARCHAR(200) NOT NULL,
    task        INT NOT NULL,
    level       INT NOT NULL,
    text        VARCHAR(4000) NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX hint_log_topic ON hint_log (topic_id);
