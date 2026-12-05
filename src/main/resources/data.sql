INSERT INTO staff_users (login, display_name, role, password_salt, password_hash) VALUES
('admin', 'Алексей Орлов', 'ADMIN', X'f0ef89b6c55a779465a294316fa33569',
 X'1778641e5720d5bd21d95e251a60a2cc97722c36965a6f4b9544fef151dd8879'),
('dispatcher', 'Ирина Волкова', 'DISPATCHER', X'61765be39221e2eece4c01998f749201',
 X'6257a3b6afebc80e1285c34ea052ca9af585f6ea95af633274a85d4e3ff8a599');

INSERT INTO buildings (street, house_number) VALUES
('ул. Калиновского', '18'),
('ул. Сурганова', '24'),
('ул. Восточная', '12А'),
('пр. Независимости', '95');

INSERT INTO issue_categories (name, response_hours) VALUES
('Электрика', 12),
('Сантехника', 24),
('Отопление', 36),
('Обслуживание дома', 48);

INSERT INTO dispatch_requests (building_id, apartment, category_id, description, status,
                               created_by, created_at, due_at, closed_at, overdue)
SELECT b.id, d.apartment, c.id, d.description, d.status, u.id,
       DATEADD('HOUR', -d.age_hours, CURRENT_TIMESTAMP(0)),
       DATEADD('HOUR', c.response_hours - d.age_hours, CURRENT_TIMESTAMP(0)),
       CASE WHEN d.closed_hours IS NOT NULL
            THEN DATEADD('HOUR', -d.closed_hours, CURRENT_TIMESTAMP(0)) END,
       d.status IN ('NEW', 'IN_PROGRESS') AND d.age_hours > c.response_hours
FROM (VALUES
    ('ул. Калиновского', '18', 42, 'Сантехника', 'Под раковиной течёт соединение холодной воды.', 'NEW', 1, NULL),
    ('ул. Сурганова', '24', 17, 'Электрика', 'Пропадает свет в коридоре квартиры.', 'IN_PROGRESS', 4, NULL),
    ('ул. Восточная', '12А', 81, 'Отопление', 'В дальней комнате батарея остаётся холодной.', 'NEW', 8, NULL),
    ('пр. Независимости', '95', 6, 'Обслуживание дома', 'Входная дверь подъезда закрывается с ударом.', 'IN_PROGRESS', 16, NULL),
    ('ул. Калиновского', '18', 35, 'Электрика', 'Лампа у двери квартиры мигает даже после замены.', 'IN_PROGRESS', 26, NULL),
    ('ул. Сурганова', '24', 52, 'Сантехника', 'Слабый напор холодной воды на кухне.', 'RESOLVED', 39, 31),
    ('ул. Восточная', '12А', 11, 'Электрика', 'У розетки в комнате отошло крепление.', 'RESOLVED', 62, 57),
    ('пр. Независимости', '95', 73, 'Отопление', 'Жилец уточнил, что обращение уже зарегистрировано.', 'CANCELLED', 84, 83)
) d(street, house_number, apartment, category, description, status, age_hours, closed_hours)
JOIN buildings b ON b.street = d.street AND b.house_number = d.house_number
JOIN issue_categories c ON c.name = d.category
JOIN staff_users u ON u.login = 'dispatcher'
ORDER BY d.age_hours DESC;

INSERT INTO request_events (request_id, author_id, event_type, from_status, to_status, happened_at)
SELECT id, created_by, 'CREATED', NULL, 'NEW', created_at
FROM dispatch_requests;

INSERT INTO request_events (request_id, author_id, event_type, from_status, to_status, happened_at)
SELECT id, created_by, 'STATUS_CHANGED', 'NEW',
       CASE WHEN status = 'CANCELLED' THEN 'CANCELLED' ELSE 'IN_PROGRESS' END,
       CASE WHEN status = 'CANCELLED' THEN closed_at ELSE DATEADD('MINUTE', 15, created_at) END
FROM dispatch_requests
WHERE status <> 'NEW';

INSERT INTO request_events (request_id, author_id, event_type, from_status, to_status, happened_at)
SELECT id, created_by, 'STATUS_CHANGED', 'IN_PROGRESS', 'RESOLVED', closed_at
FROM dispatch_requests
WHERE status = 'RESOLVED';

INSERT INTO request_events (request_id, event_type, happened_at)
SELECT id, 'OVERDUE', due_at
FROM dispatch_requests
WHERE overdue;
