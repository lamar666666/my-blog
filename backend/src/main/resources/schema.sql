CREATE TABLE IF NOT EXISTS article (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  title VARCHAR(180) NOT NULL,
  slug VARCHAR(160) NOT NULL UNIQUE,
  excerpt VARCHAR(500) NOT NULL,
  ai_summary VARCHAR(600) NULL,
  content LONGTEXT NOT NULL,
  category VARCHAR(40) NOT NULL,
  tags VARCHAR(240) NOT NULL DEFAULT '',
  cover VARCHAR(1024) NOT NULL DEFAULT '',
  published BOOLEAN NOT NULL DEFAULT FALSE,
  featured BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  published_at TIMESTAMP(6) NULL
);
CREATE TABLE IF NOT EXISTS app_metadata (
  setting_key VARCHAR(100) PRIMARY KEY,
  setting_value VARCHAR(100) NOT NULL
);
CREATE TABLE IF NOT EXISTS article_comment (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  article_id BIGINT NOT NULL,
  parent_id BIGINT NULL,
  nickname VARCHAR(30) NOT NULL,
  content VARCHAR(500) NOT NULL,
  ip_hash VARCHAR(64) NOT NULL DEFAULT '',
  created_at TIMESTAMP(6) NOT NULL,
  INDEX idx_article (article_id),
  INDEX idx_parent (parent_id)
);
CREATE TABLE IF NOT EXISTS article_embedding (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  article_id BIGINT NOT NULL,
  chunk_index INT NOT NULL,
  chunk_text TEXT NOT NULL,
  vector MEDIUMTEXT NOT NULL,
  UNIQUE KEY uk_chunk (article_id, chunk_index)
);
