ALTER TABLE refresh_tokens
ALTER COLUMN token_hash TYPE VARCHAR(64)
USING BTRIM(token_hash)::VARCHAR(64);
