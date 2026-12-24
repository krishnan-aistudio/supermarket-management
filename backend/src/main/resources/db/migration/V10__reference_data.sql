-- Roles, permissions and the top-level categories.

INSERT INTO roles (code, name, description, otp_login_allowed, second_factor_required) VALUES
    ('CUSTOMER',         'Customer',         'Shops online',                                            true,  false),
    ('DELIVERY_PARTNER', 'Delivery partner', 'Delivers orders',                                         true,  false),
    ('ADMIN',            'Administrator',    'Full access',                                             false, true),
    ('STORE_MANAGER',    'Store manager',    'Runs the store: catalogue, stock, orders, staff, reports', false, true),
    ('CASHIER',          'Cashier',          'Bills customers at the till',                             false, false),
    ('INVENTORY_STAFF',  'Inventory staff',  'Receives, counts and adjusts stock',                      false, false),
    ('PACKING_STAFF',    'Packing staff',    'Picks and packs online orders',                           false, false);

INSERT INTO permissions (code, description) VALUES
    ('shop:use',            'Shop online: cart, orders, addresses and preferences'),
    ('delivery:perform',    'Go on duty, accept assignments and send location'),
    ('dashboard:view',      'See the business dashboard'),
    ('catalogue:manage',    'Create and edit products, categories, brands and prices'),
    ('inventory:view',      'See stock levels and movements'),
    ('inventory:manage',    'Receive, count and adjust stock'),
    ('purchasing:manage',   'Manage suppliers and purchase orders'),
    ('orders:view',         'See all online orders'),
    ('orders:manage',       'Confirm, reject and cancel orders'),
    ('orders:pack',         'Pick and pack orders'),
    ('refunds:manage',      'Approve refunds'),
    ('delivery:manage',     'Manage delivery partners, zones, slots and assignments'),
    ('pos:sell',            'Create bills at the till'),
    ('pos:void',            'Void a completed bill'),
    ('marketing:manage',    'Manage offers, coupons, banners and campaigns'),
    ('reports:view',        'See sales and cashier reports'),
    ('staff:view',          'See staff accounts and roles'),
    ('staff:manage',        'Create staff, change roles, activate and deactivate'),
    ('audit:view',          'Read the audit trail'),
    ('settings:manage',     'Change store settings');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM (VALUES
    ('CUSTOMER',         ARRAY['shop:use']),
    ('DELIVERY_PARTNER', ARRAY['delivery:perform']),
    ('ADMIN',            ARRAY['dashboard:view', 'catalogue:manage', 'inventory:view', 'inventory:manage', 'purchasing:manage',
                               'orders:view', 'orders:manage', 'orders:pack', 'refunds:manage', 'delivery:manage', 'delivery:perform',
                               'pos:sell', 'pos:void', 'marketing:manage', 'reports:view', 'staff:view', 'staff:manage',
                               'audit:view', 'settings:manage']),
    ('STORE_MANAGER',    ARRAY['dashboard:view', 'catalogue:manage', 'inventory:view', 'inventory:manage', 'purchasing:manage',
                               'orders:view', 'orders:manage', 'orders:pack', 'refunds:manage', 'delivery:manage', 'delivery:perform',
                               'pos:sell', 'pos:void', 'marketing:manage', 'reports:view', 'staff:view', 'staff:manage']),
    ('CASHIER',          ARRAY['pos:sell', 'inventory:view']),
    ('INVENTORY_STAFF',  ARRAY['inventory:view', 'inventory:manage', 'purchasing:manage']),
    ('PACKING_STAFF',    ARRAY['orders:view', 'orders:pack', 'inventory:view'])
) AS grants (role_code, permission_codes)
JOIN roles r ON r.code = grants.role_code
JOIN permissions p ON p.code = ANY (grants.permission_codes);

INSERT INTO categories (name, slug, sort_order) VALUES
    ('Vegetables', 'vegetables', 10),
    ('Fruits', 'fruits', 20),
    ('Dairy products', 'dairy-products', 30),
    ('Bakery', 'bakery', 40),
    ('Rice and grains', 'rice-and-grains', 50),
    ('Snacks', 'snacks', 60),
    ('Beverages', 'beverages', 70),
    ('Frozen foods', 'frozen-foods', 80),
    ('Personal care', 'personal-care', 90),
    ('Household essentials', 'household-essentials', 100),
    ('Baby products', 'baby-products', 110),
    ('Meat and seafood', 'meat-and-seafood', 120);
