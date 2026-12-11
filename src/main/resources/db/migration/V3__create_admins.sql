CREATE TABLE tb_admins (
    id              BIGINT          AUTO_INCREMENT  PRIMARY KEY,
    username        VARCHAR(50)     NOT NULL,
    password_hash   VARCHAR(100)    NOT NULL,
    created_at      DATETIME(6)     NOT NULL,

    CONSTRAINT uq_admins_username UNIQUE (username)
);