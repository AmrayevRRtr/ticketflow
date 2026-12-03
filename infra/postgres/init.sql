\set ON_ERROR_STOP on
\getenv identity_password IDENTITY_DB_PASSWORD
\getenv catalog_password CATALOG_DB_PASSWORD
\getenv booking_password BOOKING_DB_PASSWORD
\getenv payment_password PAYMENT_DB_PASSWORD

CREATE ROLE identity_user LOGIN PASSWORD :'identity_password';
CREATE DATABASE identity_db OWNER identity_user;
REVOKE ALL ON DATABASE identity_db FROM PUBLIC;

CREATE ROLE catalog_user LOGIN PASSWORD :'catalog_password';
CREATE DATABASE catalog_db OWNER catalog_user;
REVOKE ALL ON DATABASE catalog_db FROM PUBLIC;

CREATE ROLE booking_user LOGIN PASSWORD :'booking_password';
CREATE DATABASE booking_db OWNER booking_user;
REVOKE ALL ON DATABASE booking_db FROM PUBLIC;

CREATE ROLE payment_user LOGIN PASSWORD :'payment_password';
CREATE DATABASE payment_db OWNER payment_user;
REVOKE ALL ON DATABASE payment_db FROM PUBLIC;
