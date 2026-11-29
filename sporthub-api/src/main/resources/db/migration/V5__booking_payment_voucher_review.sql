-- Extends V4 reservations to the integrated Booking/Payment/Voucher/Review contract.
-- No fabricated timestamps or financial data: unresolved legacy values fail before business DDL.
DELIMITER $$
CREATE PROCEDURE sporthub_v5_preflight()
BEGIN
 IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='payments') THEN
  IF EXISTS (SELECT booking_id FROM payments GROUP BY booking_id HAVING COUNT(*)>1) THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V5: duplicate payments per booking require explicit reconciliation';
  END IF;
 END IF;
 IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='payments') THEN
  IF EXISTS (SELECT booking_id FROM payments GROUP BY booking_id HAVING COUNT(*)>1) THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V5: duplicate payments per booking require explicit reconciliation';
  END IF;
 END IF;
 IF EXISTS (SELECT 1 FROM bookings WHERE status NOT IN ('PENDING','CONFIRMED','COMPLETED','CANCELLED','EXPIRED') OR booking_type NOT IN ('PRIVATE','OPEN_PLAY')) THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V5: unsupported booking status/type; review legacy data before retry';
 END IF;
 IF EXISTS (SELECT 1 FROM bookings b WHERE b.created_at IS NULL AND b.updated_at IS NULL AND NOT EXISTS (SELECT 1 FROM booking_details d WHERE d.booking_id=b.id AND d.created_at IS NOT NULL)) THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V5: booking creation time cannot be recovered; explicit legacy correction required';
 END IF;
END$$
CALL sporthub_v5_preflight()$$
DROP PROCEDURE sporthub_v5_preflight$$
DELIMITER ;

CREATE TABLE IF NOT EXISTS vouchers (
    id bigint not null auto_increment,
    code varchar(50) not null,
    created_at datetime(6),
    description varchar(500),
    discount_type enum ('PERCENTAGE','FIXED') not null,
    discount_value decimal(12,2) not null,
    end_at datetime(6) not null,
    max_discount_amount decimal(12,2),
    min_order_amount decimal(12,2),
    name varchar(150),
    per_user_limit integer,
    start_at datetime(6) not null,
    status varchar(30),
    updated_at datetime(6),
    usage_limit integer,
    created_by bigint,
    primary key (id),
    constraint UK_30ftp2biebbvpik8e49wlmady unique (code),
    constraint FK370ue1hndkysixfce068nhp5w foreign key (created_by) references users (id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS payments (
    id bigint not null auto_increment,
    amount decimal(12,2) not null,
    created_at datetime(6) not null,
    paid_at datetime(6),
    payment_method enum ('CASH','BANK_TRANSFER','MOMO','VNPAY') not null,
    refund_transaction_code varchar(100),
    refunded_amount decimal(12,2) not null,
    refunded_at datetime(6),
    status enum ('PENDING','COMPLETED','FAILED','PARTIALLY_REFUNDED','REFUNDED') not null,
    transaction_code varchar(100),
    updated_at datetime(6),
    booking_id bigint not null,
    user_id bigint not null,
    primary key (id),
    constraint UK_24srd8y7g0375wf5l8v4isyws unique (refund_transaction_code),
    constraint UK_8inpv30544qjykcwa6ck7pusy unique (transaction_code),
    constraint FKc52o2b1jkxttngufqp3t7jr3h foreign key (booking_id) references bookings (id),
    constraint FKj94hgy9v5fw1munb90tar2eje foreign key (user_id) references users (id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS reviews (
    id bigint not null auto_increment,
    comment TEXT,
    created_at datetime(6) not null,
    rating integer not null,
    status varchar(30),
    updated_at datetime(6),
    booking_id bigint not null,
    court_id bigint not null,
    user_id bigint not null,
    primary key (id),
    constraint UK_3p9j9vyr1qofbcxju65es206r unique (booking_id),
    constraint FK28an517hrxtt2bsg93uefugrm foreign key (booking_id) references bookings (id),
    constraint FK4h5t1av3kts38479bxw2gwrhl foreign key (court_id) references courts (id),
    constraint FKcgy7qjc1r99dp117y9en6lxye foreign key (user_id) references users (id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS voucher_usages (
    id bigint not null auto_increment,
    discount_amount decimal(12,2) not null,
    used_at datetime(6) not null,
    booking_id bigint not null,
    user_id bigint not null,
    voucher_id bigint not null,
    primary key (id),
    constraint uk_voucher_user_booking unique (voucher_id, user_id, booking_id),
    constraint FKk8lgmymda9gp2o3mpr5i3c5uc foreign key (booking_id) references bookings (id),
    constraint FKayocv8v53p94c3jr2ookjd4jq foreign key (user_id) references users (id),
    constraint FKguvf95urdn2namu0hgiasgttx foreign key (voucher_id) references vouchers (id)
) ENGINE=InnoDB;

DELIMITER $$
CREATE PROCEDURE sporthub_v5_extend_booking()
BEGIN
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='bookings' AND column_name='voucher_id') THEN
  ALTER TABLE bookings ADD COLUMN voucher_id BIGINT NULL;
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='bookings' AND column_name='min_players') THEN
  ALTER TABLE bookings ADD COLUMN min_players INT NULL;
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='bookings' AND column_name='max_players') THEN
  ALTER TABLE bookings ADD COLUMN max_players INT NULL;
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='bookings' AND column_name='join_deadline') THEN
  ALTER TABLE bookings ADD COLUMN join_deadline DATETIME(6) NULL;
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='bookings' AND column_name='cancelled_by') THEN
  ALTER TABLE bookings ADD COLUMN cancelled_by BIGINT NULL;
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='bookings' AND column_name='cancelled_at') THEN
  ALTER TABLE bookings ADD COLUMN cancelled_at DATETIME(6) NULL;
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='bookings' AND column_name='cancellation_source') THEN
  ALTER TABLE bookings ADD COLUMN cancellation_source ENUM('CUSTOMER','COURT') NULL;
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='bookings' AND column_name='cancellation_reason') THEN
  ALTER TABLE bookings ADD COLUMN cancellation_reason VARCHAR(500) NULL;
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name='bookings' AND column_name='voucher_id' AND referenced_table_name='vouchers' AND referenced_column_name='id') THEN
  ALTER TABLE bookings ADD CONSTRAINT fk_bookings_voucher FOREIGN KEY (voucher_id) REFERENCES vouchers(id);
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='booking_details' AND index_name='idx_booking_detail_occupancy') THEN
  CREATE INDEX idx_booking_detail_occupancy ON booking_details(court_id,booking_date,time_slot_id);
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='payments' AND index_name='uk_payments_booking') THEN
  ALTER TABLE payments ADD CONSTRAINT uk_payments_booking UNIQUE(booking_id);
 END IF;
END$$
CALL sporthub_v5_extend_booking()$$
DROP PROCEDURE sporthub_v5_extend_booking$$
DELIMITER ;

UPDATE bookings b SET b.created_at=COALESCE((SELECT MIN(d.created_at) FROM booking_details d WHERE d.booking_id=b.id),b.updated_at) WHERE b.created_at IS NULL;
ALTER TABLE bookings
 MODIFY booking_code VARCHAR(50) NOT NULL,
 MODIFY status ENUM('PENDING','CONFIRMED','COMPLETED','CANCELLED','EXPIRED') NOT NULL,
 MODIFY booking_type ENUM('PRIVATE','OPEN_PLAY') NOT NULL,
 MODIFY created_at DATETIME(6) NOT NULL;
