TRUNCATE users, indexing_tasks CASCADE;
-- Alice: title outranks body, published content appears in both scopes.
-- Bob: only the public note is visible to Alice. No owner can read private hits of another.
INSERT INTO users (id, username, email, password_hash, created_at, updated_at)
VALUES (1, 'Alice', 'alice@example.com', 'unused', now(), now()),
       (2, 'Bob', 'bob@example.com', 'unused', now(), now());
INSERT INTO categories (id, owner_id, name, normalized_name, created_at, updated_at)
VALUES (1, 1, 'Secret', 'secret', now(), now());
INSERT INTO documents (id, owner_id, category_id, title, content, visibility, created_at, updated_at)
VALUES (101, 1, 1, 'Spring машины', 'Running быстро', 'PUBLIC', '2025-01-01T00:00:00Z', '2025-02-01T00:00:00Z'),
       (102, 1, null, 'Записка', 'Spring', 'PRIVATE', '2025-01-02T00:00:00Z', '2025-02-03T00:00:00Z'),
       (103, 2, null, 'Spring Bob', 'Spring', 'PUBLIC', '2025-01-03T00:00:00Z', '2025-02-02T00:00:00Z'),
       (104, 2, null, 'Spring private', 'Never disclose', 'PRIVATE', '2025-01-04T00:00:00Z', '2025-02-04T00:00:00Z'),
       (105, 1, null, 'Languages', E'~~~\nC++ C# Node.js\n~~~', 'PRIVATE', now(), now()),
       (106, 1, null, 'Fragments', repeat('needle ' || repeat('word ', 42) || '. ', 6), 'PRIVATE', now(), now()),
       (107, 1, null, 'Spring', '## Spring', 'PRIVATE', '2025-01-02T00:00:00Z', '2025-02-03T00:00:00Z');
INSERT INTO tags (id, owner_id, name, created_at) VALUES (1, 1, 'java', now()), (2, 1, 'jwt', now());
INSERT INTO document_tags (document_id, tag_id, owner_id) VALUES (101, 1, 1), (101, 2, 1), (102, 1, 1);
