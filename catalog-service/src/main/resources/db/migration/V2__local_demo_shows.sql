insert into shows (id, owner_id, title, city, starts_at, status) values
    ('11111111-1111-1111-1111-111111111111', '00000000-0000-0000-0000-00000000b001',
     'Almaty Jazz Night', 'Almaty', current_timestamp + interval '14 days', 'PUBLISHED'),
    ('11111111-1111-1111-1111-111111111112', '00000000-0000-0000-0000-00000000b001',
     'Astana Film Gala', 'Astana', current_timestamp + interval '21 days', 'PUBLISHED');

-- Seat UUIDs remain stable across fresh databases so the HTTP examples can reference them.
with demo_shows (show_id, seat_id_prefix, row_count, seats_per_row, price_minor) as (
    values
        ('11111111-1111-1111-1111-111111111111'::uuid, '22222222-2222-2222-2222-2222222222', 3, 4, 40000),
        ('11111111-1111-1111-1111-111111111112'::uuid, '33333333-3333-3333-3333-3333333333', 2, 4, 65000)
)
insert into seats (id, show_id, row_number, seat_number, price_minor, currency, status)
select (demo.seat_id_prefix || lpad(((r.row_number - 1) * demo.seats_per_row + s.seat_number)::text, 2, '0'))::uuid,
       demo.show_id, r.row_number, s.seat_number, demo.price_minor, 'KZT', 'AVAILABLE'
from demo_shows demo
cross join lateral generate_series(1, demo.row_count) as r(row_number)
cross join lateral generate_series(1, demo.seats_per_row) as s(seat_number);
