insert into identity_users (id, email, password_hash, display_name, failed_attempts) values
    ('00000000-0000-0000-0000-00000000a001', 'admin@ticketflow.test', '$2b$10$q4LOISw1CYY/I0wEP0le4eAEDDmSl3lE13IBfZAiFz9//9USPK6ei', 'Demo admin', 0),
    ('00000000-0000-0000-0000-00000000b001', 'organiser@ticketflow.test', '$2b$10$q4LOISw1CYY/I0wEP0le4eAEDDmSl3lE13IBfZAiFz9//9USPK6ei', 'Demo organiser', 0),
    ('00000000-0000-0000-0000-00000000c001', 'attendee@ticketflow.test', '$2b$10$q4LOISw1CYY/I0wEP0le4eAEDDmSl3lE13IBfZAiFz9//9USPK6ei', 'Demo attendee', 0);

insert into identity_user_roles (user_id, role) values
    ('00000000-0000-0000-0000-00000000a001', 'ADMIN'),
    ('00000000-0000-0000-0000-00000000b001', 'ORGANISER'),
    ('00000000-0000-0000-0000-00000000c001', 'ATTENDEE');
