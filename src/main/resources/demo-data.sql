-- ============================================================================
-- Демонстрационные данные: клиенты, учетные записи, каталог, аренды и платежи.
-- Даты задаются относительно текущего времени, поэтому статистика наглядна в любой день.
-- Каждая часть вставляется только в пустую таблицу, повторный запуск ничего не меняет.
--
-- Учетные записи: staff / staff123 (сотрудник), client / client123 (клиент).
-- ============================================================================

-- Клиенты. Два разных клиента с одинаковым ФИО (Козловы) показывают, как карточки
-- различаются в списках: рядом с ФИО выводится номер карточки.
INSERT INTO customers (full_name, phone, email)
SELECT v.full_name, v.phone, v.email
FROM (VALUES
    ('Иванов Пётр Сергеевич',      '+7 900 000-00-01', 'ivanov@example.ru'),
    ('Петрова Анна Владимировна',  '+7 900 000-00-02', 'petrova@example.ru'),
    ('Сидоров Алексей Николаевич', '+7 900 000-00-03', 'sidorov@example.ru'),
    ('Кузнецова Мария Дмитриевна', '+7 900 000-00-04', 'kuznetsova@example.ru'),
    ('Смирнов Денис Олегович',     '+7 900 000-00-05', 'smirnov@example.ru'),
    ('Попова Елена Игоревна',      '+7 900 000-00-06', 'popova@example.ru'),
    ('Васильев Илья Андреевич',    '+7 900 000-00-07', 'vasiliev@example.ru'),
    ('Морозова Ольга Павловна',    '+7 900 000-00-08', 'morozova@example.ru'),
    ('Козлов Дмитрий Андреевич',   '+7 900 000-00-09', 'kozlov@example.ru'),
    ('Козлов Дмитрий Андреевич',   '+7 900 000-00-10', NULL)
) AS v(full_name, phone, email)
WHERE NOT EXISTS (SELECT 1 FROM customers);

-- Сотрудник пункта
INSERT INTO users (login, password_hash, role_id, full_name, enabled)
SELECT 'staff', '$2a$10$RtY.j3drkDDwi/vsf2vn9OuR50qwIyReHKpfV5CFTGmhbCneULxHK', r.id, 'Соколов Андрей Викторович', TRUE
FROM roles r
WHERE r.name = 'STAFF'
  AND NOT EXISTS (SELECT 1 FROM users WHERE lower(login) = 'staff');

-- Клиент с учетной записью, привязанной к клиенту Иванову
INSERT INTO users (login, password_hash, role_id, customer_id, enabled)
SELECT 'client', '$2a$10$XBUVYz1sXo2ZYBj6375tpeeorD2hCCz9gBKCB2ZMw5voioexMl2JK', r.id, c.id, TRUE
FROM roles r, customers c
WHERE r.name = 'CLIENT' AND c.full_name = 'Иванов Пётр Сергеевич'
  AND NOT EXISTS (SELECT 1 FROM users WHERE lower(login) = 'client');

-- Категории
INSERT INTO categories (name)
SELECT v.name
FROM (VALUES ('Лыжи'), ('Сноуборды'), ('Лыжные ботинки'), ('Коньки'), ('Велосипеды'), ('Ролики'), ('Самокаты')) AS v(name)
WHERE NOT EXISTS (SELECT 1 FROM categories);

-- Тарифы: цена часа и цена суток в рублях
INSERT INTO tariffs (category_id, price_per_hour, price_per_day)
SELECT c.id, v.hour, v.day
FROM (VALUES
    ('Лыжи',           300.00, 1200.00),
    ('Сноуборды',      300.00, 1200.00),
    ('Лыжные ботинки', 200.00,  800.00),
    ('Коньки',         200.00,  700.00),
    ('Велосипеды',     250.00, 1000.00),
    ('Ролики',         200.00,  700.00),
    ('Самокаты',       150.00,  500.00)
) AS v(name, hour, day)
JOIN categories c ON c.name = v.name
WHERE NOT EXISTS (SELECT 1 FROM tariffs);

-- Единицы инвентаря
INSERT INTO inventory_items (inventory_number, name, category_id, size, condition, status)
SELECT v.number, v.name, c.id, v.size, v.cond, v.stat
FROM (VALUES
    ('SKI-001',    'Горные лыжи Salomon',            'Лыжи',           '170',     'GOOD',    'AVAILABLE'),
    ('SKI-002',    'Горные лыжи Salomon',            'Лыжи',           '160',     'GOOD',    'AVAILABLE'),
    ('SKI-003',    'Горные лыжи Fischer',            'Лыжи',           '180',     'GOOD',    'AVAILABLE'),
    ('SKI-004',    'Горные лыжи Fischer',            'Лыжи',           '150',     'WORN',    'AVAILABLE'),
    ('SKI-005',    'Горные лыжи Fischer',            'Лыжи',           '165',     'DAMAGED', 'IN_REPAIR'),
    ('BOARD-001',  'Сноуборд Burton',                'Сноуборды',      '155',     'GOOD',    'AVAILABLE'),
    ('BOARD-002',  'Сноуборд Burton',                'Сноуборды',      '160',     'GOOD',    'AVAILABLE'),
    ('BOARD-003',  'Сноуборд Jones',                 'Сноуборды',      '152',     'NEW',     'AVAILABLE'),
    ('BOOT-001',   'Лыжные ботинки Atomic',          'Лыжные ботинки', '26/26.5', 'GOOD',    'AVAILABLE'),
    ('BOOT-002',   'Лыжные ботинки Atomic',          'Лыжные ботинки', '27/27.5', 'GOOD',    'AVAILABLE'),
    ('BOOT-003',   'Лыжные ботинки Salomon',         'Лыжные ботинки', '28/28.5', 'GOOD',    'AVAILABLE'),
    ('BOOT-004',   'Лыжные ботинки Salomon',         'Лыжные ботинки', '29/29.5', 'WORN',    'AVAILABLE'),
    ('BOOT-005',   'Лыжные ботинки Rossignol',       'Лыжные ботинки', '25/25.5', 'DAMAGED', 'WRITTEN_OFF'),
    ('SKATE-001',  'Коньки хоккейные Bauer',         'Коньки',         '42',      'GOOD',    'AVAILABLE'),
    ('SKATE-002',  'Коньки хоккейные Bauer',         'Коньки',         '43',      'GOOD',    'AVAILABLE'),
    ('SKATE-003',  'Коньки фигурные Jackson',        'Коньки',         '38',      'GOOD',    'AVAILABLE'),
    ('SKATE-004',  'Коньки фигурные Jackson',        'Коньки',         '39',      'WORN',    'AVAILABLE'),
    ('BIKE-001',   'Велосипед горный Trek',          'Велосипеды',     'M',       'GOOD',    'AVAILABLE'),
    ('BIKE-002',   'Велосипед горный Trek',          'Велосипеды',     'L',       'GOOD',    'AVAILABLE'),
    ('BIKE-003',   'Велосипед горный Stels',         'Велосипеды',     '17',      'GOOD',    'AVAILABLE'),
    ('BIKE-004',   'Велосипед городской Stels',      'Велосипеды',     '19',      'WORN',    'AVAILABLE'),
    ('ROLL-001',   'Ролики Rollerblade',             'Ролики',         '41',      'GOOD',    'AVAILABLE'),
    ('ROLL-002',   'Ролики Rollerblade',             'Ролики',         '42',      'GOOD',    'AVAILABLE'),
    ('ROLL-003',   'Ролики Rollerblade',             'Ролики',         '38',      'GOOD',    'AVAILABLE'),
    ('ROLL-004',   'Ролики K2',                      'Ролики',         '44',      'DAMAGED', 'IN_REPAIR'),
    ('SCOOT-001',  'Самокат городской Ninebot',      'Самокаты',       '-',       'GOOD',    'AVAILABLE'),
    ('SCOOT-002',  'Самокат городской Ninebot',      'Самокаты',       '-',       'GOOD',    'AVAILABLE'),
    ('SCOOT-003',  'Самокат детский Small',          'Самокаты',       '-',       'WORN',    'AVAILABLE')
) AS v(number, name, category, size, cond, stat)
JOIN categories c ON c.name = v.category
WHERE NOT EXISTS (SELECT 1 FROM inventory_items);

-- Аренды и платежи вставляются одним оператором.
-- Сроки заданы в часах относительно начала текущего часа.
-- Стоимость каждой аренды посчитана по формуле из пояснительной записки.
-- Среди аренд есть просроченная выдача (SKATE-002: срок возврата прошел, инвентарь не возвращен)
-- и истекшая бронь (SCOOT-002: клиент не забрал инвентарь до конца срока).
WITH t AS (SELECT date_trunc('hour', CURRENT_TIMESTAMP) AS ts),
ins AS (
    INSERT INTO rentals (customer_id, item_id, staff_user_id, start_time, planned_end, actual_end, status, total_cost)
    SELECT c.id,
           i.id,
           CASE WHEN r.status IN ('BOOKED', 'EXPIRED') THEN NULL ELSE u.id END,
           t.ts + make_interval(hours => r.start_h),
           t.ts + make_interval(hours => r.planned_h),
           t.ts + make_interval(hours => r.actual_h),
           r.status,
           r.cost
    FROM t
    CROSS JOIN (VALUES
        ('Иванов Пётр Сергеевич',      'SKI-001',    -483,  -435,  -435, 'RETURNED', 2400.00),
        ('Петрова Анна Владимировна',  'BOARD-001',  -432,  -384,  -379, 'RETURNED', 2400.00),
        ('Сидоров Алексей Николаевич', 'SKATE-001',  -362,  -358,  -358, 'RETURNED',  700.00),
        ('Кузнецова Мария Дмитриевна', 'BIKE-001',   -288,  -240,  -240, 'RETURNED', 2000.00),
        ('Смирнов Денис Олегович',     'ROLL-001',   -217,  -213,  -213, 'RETURNED',  700.00),
        ('Смирнов Денис Олегович',     'ROLL-002',   -217,  -213,  -213, 'RETURNED',  700.00),
        ('Попова Елена Игоревна',      'BOOT-001',   -146,   -98,   -96, 'RETURNED', 1600.00),
        ('Васильев Илья Андреевич',    'SCOOT-001',   -76,   -51,   -51, 'RETURNED',  650.00),
        ('Иванов Пётр Сергеевич',      'SKI-002',    -960,  -936,  -936, 'RETURNED', 1200.00),
        ('Морозова Ольга Павловна',    'SKATE-003',   -44,   -20,   -21, 'RETURNED',  700.00),
        ('Сидоров Алексей Николаевич', 'BIKE-002',     -5,    19, NULL, 'ACTIVE',   1000.00),
        ('Петрова Анна Владимировна',  'SKATE-002',   -30,    -6, NULL, 'ACTIVE',    700.00),
        ('Кузнецова Мария Дмитриевна', 'SKI-003',      -3,    21, NULL, 'ACTIVE',   1200.00),
        ('Кузнецова Мария Дмитриевна', 'BOOT-003',     -3,    21, NULL, 'ACTIVE',    800.00),
        ('Иванов Пётр Сергеевич',      'BOARD-003',    26,    50, NULL, 'BOOKED',   1200.00),
        ('Смирнов Денис Олегович',     'ROLL-003',      5,     9, NULL, 'BOOKED',    700.00),
        ('Васильев Илья Андреевич',    'SCOOT-002',   -40,   -16, NULL, 'EXPIRED',   500.00)
    ) AS r(customer, item, start_h, planned_h, actual_h, status, cost)
    JOIN customers c ON c.full_name = r.customer
    JOIN inventory_items i ON i.inventory_number = r.item
    JOIN users u ON u.login = 'staff'
    WHERE NOT EXISTS (SELECT 1 FROM rentals)
    RETURNING id, item_id, start_time
)
-- Платежи. Аренда находится по единице инвентаря и времени начала.
INSERT INTO payments (rental_id, amount, kind, paid_at)
SELECT ins.id, p.amount, p.kind, t.ts + make_interval(hours => p.paid_h)
FROM t
CROSS JOIN (VALUES
    ('SKI-001',   -483, 'RENT',       2400.00, -483),
    ('BOARD-001', -432, 'RENT',       2400.00, -432),
    ('BOARD-001', -432, 'LATE_FEE',   2250.00, -379),
    ('SKATE-001', -362, 'RENT',        700.00, -362),
    ('BIKE-001',  -288, 'RENT',       2000.00, -288),
    ('BIKE-001',  -288, 'DAMAGE_FEE', 1500.00, -240),
    ('ROLL-001',  -217, 'RENT',        700.00, -217),
    ('ROLL-002',  -217, 'RENT',        700.00, -217),
    ('BOOT-001',  -146, 'RENT',       1600.00, -146),
    ('BOOT-001',  -146, 'LATE_FEE',    600.00,  -96),
    ('SCOOT-001',  -76, 'RENT',        650.00,  -76),
    ('SKI-002',   -960, 'RENT',       1200.00, -960),
    ('SKATE-003',  -44, 'RENT',        700.00,  -44),
    ('BIKE-002',    -5, 'RENT',       1000.00,   -5),
    ('SKATE-002',  -30, 'RENT',        700.00,  -30),
    ('SKI-003',     -3, 'RENT',       1200.00,   -3),
    ('BOOT-003',    -3, 'RENT',        800.00,   -3)
) AS p(item, start_h, kind, amount, paid_h)
JOIN inventory_items i ON i.inventory_number = p.item
JOIN ins ON ins.item_id = i.id AND ins.start_time = t.ts + make_interval(hours => p.start_h)
WHERE NOT EXISTS (SELECT 1 FROM payments);
