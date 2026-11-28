-- V2__seed_categories_and_merchant_rules.sql

INSERT INTO categories (id, user_id, name, icon_key, color_hex, is_system, sort_order) VALUES
    ('cat_food',          NULL, 'Food & Dining',   'restaurant',       '#FF6B6B', TRUE, 10),
    ('cat_groceries',     NULL, 'Groceries',       'shopping_cart',    '#4ECDC4', TRUE, 20),
    ('cat_travel',        NULL, 'Travel & Fuel',   'directions_car',   '#45B7D1', TRUE, 30),
    ('cat_bills',         NULL, 'Bills & Recharge','receipt_long',     '#FFA07A', TRUE, 40),
    ('cat_shopping',      NULL, 'Shopping',        'shopping_bag',     '#A29BFE', TRUE, 50),
    ('cat_health',        NULL, 'Health',          'medical_services', '#55EFC4', TRUE, 60),
    ('cat_subscriptions', NULL, 'Subscriptions',   'subscriptions',    '#FD79A8', TRUE, 70),
    ('cat_transfers',     NULL, 'Transfers',       'swap_horiz',       '#74B9FF', TRUE, 80),
    ('cat_other',         NULL, 'Other',           'category',         '#B2BEC3', TRUE, 90);

INSERT INTO merchant_category_rules (id, user_id, keyword, category_id, priority) VALUES
    (gen_random_uuid(), NULL, 'swiggy',       'cat_food',          100),
    (gen_random_uuid(), NULL, 'zomato',       'cat_food',          100),
    (gen_random_uuid(), NULL, 'starbucks',    'cat_food',          100),
    (gen_random_uuid(), NULL, 'dominos',      'cat_food',          100),
    (gen_random_uuid(), NULL, 'mcdonalds',    'cat_food',          100),
    (gen_random_uuid(), NULL, 'kfc',          'cat_food',          100),
    (gen_random_uuid(), NULL, 'chai',         'cat_food',          100),
    (gen_random_uuid(), NULL, 'cafe',         'cat_food',          100),

    (gen_random_uuid(), NULL, 'blinkit',      'cat_groceries',     100),
    (gen_random_uuid(), NULL, 'zepto',        'cat_groceries',     100),
    (gen_random_uuid(), NULL, 'bigbasket',    'cat_groceries',     100),
    (gen_random_uuid(), NULL, 'instamart',    'cat_groceries',     100),
    (gen_random_uuid(), NULL, 'dmart',        'cat_groceries',     100),
    (gen_random_uuid(), NULL, 'jiomart',      'cat_groceries',     100),
    (gen_random_uuid(), NULL, 'reliance fresh','cat_groceries',    100),

    (gen_random_uuid(), NULL, 'uber',         'cat_travel',        100),
    (gen_random_uuid(), NULL, 'ola',          'cat_travel',        100),
    (gen_random_uuid(), NULL, 'rapido',       'cat_travel',        100),
    (gen_random_uuid(), NULL, 'irctc',        'cat_travel',        100),
    (gen_random_uuid(), NULL, 'indigo',       'cat_travel',        100),
    (gen_random_uuid(), NULL, 'makemytrip',   'cat_travel',        100),
    (gen_random_uuid(), NULL, 'indianoil',    'cat_travel',        100),
    (gen_random_uuid(), NULL, 'bpcl',         'cat_travel',        100),
    (gen_random_uuid(), NULL, 'hpcl',         'cat_travel',        100),
    (gen_random_uuid(), NULL, 'fastag',       'cat_travel',        100),

    (gen_random_uuid(), NULL, 'airtel',       'cat_bills',         100),
    (gen_random_uuid(), NULL, 'jio',          'cat_bills',         100),
    (gen_random_uuid(), NULL, 'vi ',          'cat_bills',         100),
    (gen_random_uuid(), NULL, 'bescom',       'cat_bills',         100),
    (gen_random_uuid(), NULL, 'tatapower',    'cat_bills',         100),
    (gen_random_uuid(), NULL, 'adani',        'cat_bills',         100),
    (gen_random_uuid(), NULL, 'bbps',         'cat_bills',         100),

    (gen_random_uuid(), NULL, 'amazon',       'cat_shopping',      100),
    (gen_random_uuid(), NULL, 'flipkart',     'cat_shopping',      100),
    (gen_random_uuid(), NULL, 'myntra',       'cat_shopping',      100),
    (gen_random_uuid(), NULL, 'nykaa',        'cat_shopping',      100),
    (gen_random_uuid(), NULL, 'ajio',         'cat_shopping',      100),
    (gen_random_uuid(), NULL, 'decathlon',    'cat_shopping',      100),

    (gen_random_uuid(), NULL, 'apollo',       'cat_health',        100),
    (gen_random_uuid(), NULL, 'pharmeasy',    'cat_health',        100),
    (gen_random_uuid(), NULL, '1mg',          'cat_health',        100),
    (gen_random_uuid(), NULL, 'netmeds',      'cat_health',        100),
    (gen_random_uuid(), NULL, 'practo',       'cat_health',        100),

    (gen_random_uuid(), NULL, 'netflix',      'cat_subscriptions', 100),
    (gen_random_uuid(), NULL, 'spotify',      'cat_subscriptions', 100),
    (gen_random_uuid(), NULL, 'youtube',      'cat_subscriptions', 100),
    (gen_random_uuid(), NULL, 'hotstar',      'cat_subscriptions', 100),
    (gen_random_uuid(), NULL, 'apple',        'cat_subscriptions', 100),
    (gen_random_uuid(), NULL, 'google play',  'cat_subscriptions', 100);
