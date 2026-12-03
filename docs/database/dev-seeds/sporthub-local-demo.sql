-- Run via scripts/seed_local_demo.py. The runner supplies the OSM staging table and COMMIT/ROLLBACK.
SET time_zone = '+00:00';
CREATE TEMPORARY TABLE demo_preflight (
    ok TINYINT NOT NULL CHECK (ok = 1)
);
SET @lock_name = CONCAT('sporthub-demo:', DATABASE());
INSERT INTO demo_preflight VALUES
    (GET_LOCK(@lock_name, 10)),
    ((SELECT COUNT(*) FROM flyway_schema_history WHERE version='24' AND success=1)),
    (@@foreign_key_checks),
    (@@unique_checks);

START TRANSACTION;
SET @now = UTC_TIMESTAMP(6);
SET @today = DATE(@now + INTERVAL 7 HOUR);
SET @owner = (SELECT id FROM users WHERE username='owner01' AND status='ACTIVE');
SET @staff = (SELECT id FROM users WHERE username='staff01' AND status='ACTIVE');
SET @admin = (SELECT id FROM users WHERE username='admin01' AND status='ACTIVE');
SET @player = (SELECT id FROM users WHERE username='user01' AND status='ACTIVE');
SET @player2 = (SELECT id FROM users WHERE username='user02' AND status='ACTIVE');
SET @football = (SELECT id FROM sports WHERE name='Football' AND status='ACTIVE');
SET @slot = (SELECT id FROM time_slots WHERE start_time='08:00:00' AND end_time='09:00:00' LIMIT 1);
INSERT INTO demo_preflight VALUES
    (@owner IS NOT NULL AND @staff IS NOT NULL AND @admin IS NOT NULL
     AND @player IS NOT NULL AND @player2 IS NOT NULL AND @football IS NOT NULL AND @slot IS NOT NULL);

CREATE TEMPORARY TABLE demo_rank_points (
    user_id BIGINT NOT NULL, sport_id BIGINT NOT NULL, rating INT NOT NULL, tier VARCHAR(30) NOT NULL,
    PRIMARY KEY (user_id, sport_id)
);
INSERT INTO demo_rank_points
SELECT user_id, sport_id, tier_index * 100 + MOD(user_number * 13 + sport_number * 17, 95),
       ELT(tier_index + 1, 'IRON','BRONZE','SILVER','GOLD','PLATINUM',
           'EMERALD','DIAMOND','MASTER','GRANDMASTER','CHALLENGER')
FROM (
    SELECT user_id, sport_id, user_number, sport_number, MOD(user_number + sport_number * 3, 10) AS tier_index
    FROM (SELECT id user_id, ROW_NUMBER() OVER (ORDER BY id) user_number FROM users WHERE status='ACTIVE') players
    CROSS JOIN (SELECT id sport_id, ROW_NUMBER() OVER (ORDER BY id) sport_number FROM sports WHERE status='ACTIVE') catalog
) tiers;

UPDATE user_sport_ranks r JOIN demo_rank_points p ON p.user_id=r.user_id AND p.sport_id=r.sport_id
SET r.rank_tier=p.tier, r.rating_points=p.rating, r.updated_at=@now
WHERE r.rating_points=0 AND r.rank_tier='IRON' AND r.ranked_matches=0
  AND r.wins=0 AND r.losses=0 AND r.draws=0 AND p.rating<>0
  AND NOT EXISTS (SELECT 1 FROM user_season_enrollments e WHERE e.user_sport_rank_id=r.id)
  AND NOT EXISTS (
      SELECT 1 FROM match_participants m JOIN matches x ON x.id=m.match_id
      JOIN tournaments t ON t.id=x.tournament_id WHERE m.user_id=r.user_id AND t.sport_id=r.sport_id
  );

INSERT INTO user_sport_ranks (user_id,sport_id,rating_points,rank_tier,ranked_matches,wins,losses,draws,created_at,updated_at)
SELECT p.user_id,p.sport_id,p.rating,p.tier,0,0,0,0,@now,@now
FROM demo_rank_points p LEFT JOIN user_sport_ranks r ON r.user_id=p.user_id AND r.sport_id=p.sport_id
WHERE r.id IS NULL;

-- The directory lists mapped locations. Its placeholder fields are inactive for booking.
UPDATE venues v JOIN demo_osm o ON v.name=CONCAT('Sân bóng đá (OSM ',o.osm_id,')')
    AND v.description LIKE CONCAT('Nguồn © OpenStreetMap contributors: https://www.openstreetmap.org/',o.osm_id,' ·%')
SET v.name=o.name,v.address=o.address,v.updated_at=@now
WHERE o.name<>v.name AND v.latitude=o.latitude AND v.longitude=o.longitude;

INSERT INTO venues (owner_id,name,address,city,ward,latitude,longitude,status,description,created_at,updated_at)
SELECT @owner,o.name,o.address,'Thành phố Hồ Chí Minh',NULLIF(o.ward,''),o.latitude,o.longitude,'ACTIVE',
       CONCAT('Nguồn © OpenStreetMap contributors: https://www.openstreetmap.org/',o.osm_id,
              ' · Dữ liệu bản đồ, chưa xác minh dịch vụ đặt sân.'),@now,@now
FROM demo_osm o
WHERE NOT EXISTS (
    SELECT 1 FROM venues v
    WHERE v.description LIKE CONCAT('%https://www.openstreetmap.org/',o.osm_id,' ·%')
       OR (v.name=o.name AND ABS(v.latitude-o.latitude)<0.00045 AND ABS(v.longitude-o.longitude)<0.00045)
);

INSERT INTO courts (venue_id,sport_id,name,status,open_play_enabled,created_at,updated_at)
SELECT v.id,@football,'Sân bóng đá','INACTIVE',FALSE,@now,@now
FROM venues v
WHERE v.description LIKE 'Nguồn © OpenStreetMap contributors:%'
  AND NOT EXISTS (SELECT 1 FROM courts c WHERE c.venue_id=v.id AND c.sport_id=@football);

-- Bookable operational fixtures use an expressly fictional venue.
SET @demo_name = '[Demo] Sân SportHub TP.HCM';
INSERT INTO venues (owner_id,name,address,city,district,ward,latitude,longitude,status,open_time,close_time,description,created_at,updated_at)
SELECT @owner,@demo_name,'Địa điểm giả lập tại Quận 1','Thành phố Hồ Chí Minh','Quận 1','Phường Bến Nghé',
       10.7798,106.6990,'ACTIVE','07:00','21:00','Dữ liệu demo SportHub SHLOCAL24',@now,@now
WHERE NOT EXISTS (SELECT 1 FROM venues WHERE name=@demo_name AND owner_id=@owner);
SET @venue = (SELECT id FROM venues WHERE name=@demo_name AND owner_id=@owner);

INSERT INTO courts (venue_id,sport_id,name,court_type,capacity,status,price_per_hour,peak_price_per_hour,
                    peak_start_time,peak_end_time,open_play_enabled,open_play_max_capacity,created_at,updated_at)
SELECT @venue,@football,'Sân bóng 5 người','5 người',10,'AVAILABLE',180000,230000,'17:00','21:00',TRUE,10,@now,@now
WHERE NOT EXISTS (SELECT 1 FROM courts WHERE venue_id=@venue AND name='Sân bóng 5 người');
SET @court = (SELECT id FROM courts WHERE venue_id=@venue AND name='Sân bóng 5 người');

INSERT INTO court_schedules (court_id,day_of_week,open_time,close_time,is_active,created_at,updated_at)
SELECT @court,days.n,'07:00','21:00',1,@now,@now
FROM (SELECT 1 n UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7) days
WHERE NOT EXISTS (SELECT 1 FROM court_schedules WHERE court_id=@court AND day_of_week=days.n);
INSERT INTO court_prices (court_id,time_slot_id,price,status,created_at,updated_at)
SELECT @court,s.id,IF(s.start_time>='17:00',230000,180000),'ACTIVE',@now,@now
FROM time_slots s WHERE s.start_time>='07:00' AND s.end_time<='21:00'
  AND NOT EXISTS (SELECT 1 FROM court_prices p WHERE p.court_id=@court AND p.time_slot_id=s.id);

INSERT INTO teams (owner_user_id,sport_id,name,description,status,created_at,updated_at)
SELECT p.user_id,p.sport_id,CONCAT('[Demo] ',s.name,' ',u.username),'Đội giao hữu SportHub SHLOCAL24','ACTIVE',@now,@now
FROM demo_rank_points p JOIN sports s ON s.id=p.sport_id JOIN users u ON u.id=p.user_id
WHERE u.username IN ('user01','user02','user03','user04')
  AND NOT EXISTS (SELECT 1 FROM teams t WHERE t.owner_user_id=p.user_id AND t.sport_id=p.sport_id
                  AND t.name=CONCAT('[Demo] ',s.name,' ',u.username));

INSERT INTO vouchers (code,name,description,discount_type,discount_value,min_order_amount,start_at,end_at,
                      usage_limit,per_user_limit,status,created_by,created_at,updated_at)
SELECT 'SHLOCAL24','[Demo] Giảm 20.000đ','Voucher mô phỏng','FIXED',20000,100000,@now - INTERVAL 30 DAY,
       @now + INTERVAL 90 DAY,100,1,'ACTIVE',@admin,@now,@now
WHERE NOT EXISTS (SELECT 1 FROM vouchers WHERE code='SHLOCAL24');
SET @voucher = (SELECT id FROM vouchers WHERE code='SHLOCAL24');

INSERT INTO bookings (user_id,created_by,booking_code,booking_date,subtotal,discount_amount,total_amount,status,
                      booking_type,note,voucher_id,created_at,updated_at)
SELECT @player,@player,'SHLOCAL24-COMPLETE',@today - INTERVAL 1 DAY,180000,20000,160000,'COMPLETED',
       'PRIVATE','[Demo] Đơn đã hoàn tất',@voucher,@now - INTERVAL 2 DAY,@now - INTERVAL 1 DAY
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE booking_code='SHLOCAL24-COMPLETE');
SET @completed = (SELECT id FROM bookings WHERE booking_code='SHLOCAL24-COMPLETE');

INSERT INTO bookings (user_id,created_by,booking_code,booking_date,subtotal,discount_amount,total_amount,status,
                      booking_type,note,min_players,max_players,join_deadline,created_at,updated_at)
SELECT @player,@player,'SHLOCAL24-OPEN',@today + INTERVAL 2 DAY,180000,0,180000,'CONFIRMED','OPEN_PLAY',
       '[Demo] Đơn giao hữu',2,10,TIMESTAMP(@today + INTERVAL 2 DAY,'00:30:00'),@now,@now
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE booking_code='SHLOCAL24-OPEN');
SET @open = (SELECT id FROM bookings WHERE booking_code='SHLOCAL24-OPEN');

INSERT INTO booking_details (booking_id,court_id,time_slot_id,booking_date,unit_price,created_at)
SELECT b.id,@court,@slot,b.booking_date,b.subtotal,b.created_at FROM bookings b
WHERE b.id IN (@open,@completed) AND NOT EXISTS (SELECT 1 FROM booking_details d WHERE d.booking_id=b.id);

INSERT INTO payments (booking_id,user_id,payment_method,transaction_code,amount,status,paid_at,created_at,updated_at,
                      revenue_owner_id,revenue_venue_id,refunded_amount)
SELECT b.id,b.user_id,'CASH',CONCAT(b.booking_code,'-CASH'),b.total_amount,'COMPLETED',
       b.created_at,b.created_at,b.updated_at,@owner,@venue,0
FROM bookings b WHERE b.id IN (@open,@completed)
  AND NOT EXISTS (SELECT 1 FROM payments p WHERE p.booking_id=b.id);

INSERT INTO voucher_usages (voucher_id,user_id,booking_id,discount_amount,used_at)
SELECT b.voucher_id,b.user_id,b.id,b.discount_amount,b.created_at FROM bookings b
WHERE b.id=@completed AND NOT EXISTS (SELECT 1 FROM voucher_usages u WHERE u.booking_id=b.id);

INSERT INTO reviews (booking_id,court_id,user_id,rating,comment,status,created_at,updated_at)
SELECT @completed,@court,@player,5,'[Demo] Sân dễ tìm, trải nghiệm đặt sân thuận tiện.','VISIBLE',@now,@now
WHERE NOT EXISTS (SELECT 1 FROM reviews WHERE booking_id=@completed AND court_id=@court AND user_id=@player);

INSERT INTO open_play_sessions (booking_id,court_id,title,description,level,capacity,start_at,end_at,join_deadline,
                                existing_group_size,fee_per_person_vnd)
SELECT @open,@court,'[Demo] Giao hữu bóng đá buổi sáng','Kèo bóng đá 5 người','ANY',10,
       TIMESTAMP(booking_date,'01:00:00'),TIMESTAMP(booking_date,'02:00:00'),join_deadline,1,18000
FROM bookings WHERE id=@open AND NOT EXISTS (SELECT 1 FROM open_play_sessions WHERE booking_id=@open);
SET @session = (SELECT id FROM open_play_sessions WHERE booking_id=@open);

INSERT INTO booking_participants (booking_id,user_id,joined_at)
SELECT @open,@player2,@now
WHERE NOT EXISTS (SELECT 1 FROM booking_participants WHERE booking_id=@open AND user_id=@player2);

INSERT INTO open_play_direct_guests (session_id,command_id,name,phone,notes,added_by,added_at)
SELECT @session,'f24d0000-0000-4000-8000-000000000001','Khách giao hữu mẫu','0000000000','Dữ liệu demo',@player,@now
WHERE NOT EXISTS (SELECT 1 FROM open_play_direct_guests WHERE command_id='f24d0000-0000-4000-8000-000000000001');

INSERT INTO support_conversations (customer_user_id,initiated_by_user_id,venue_id,assigned_staff_id,subject,status,
                                   version,created_at,updated_at,assigned_at,last_message_at)
SELECT @player,@player,@venue,@staff,'[Demo] Hỏi về lịch giao hữu','OPEN',0,@now,@now,@now,@now
WHERE NOT EXISTS (SELECT 1 FROM support_conversations WHERE customer_user_id=@player AND venue_id=@venue
                  AND subject='[Demo] Hỏi về lịch giao hữu');
SET @support = (SELECT id FROM support_conversations WHERE customer_user_id=@player AND venue_id=@venue
                AND subject='[Demo] Hỏi về lịch giao hữu');

INSERT INTO support_messages (conversation_id,sender_id,content,is_deleted,message_type,sent_at)
SELECT @support,@player,'Mình có cần đến sớm trước giờ giao hữu không?',0,'TEXT',@now
WHERE NOT EXISTS (SELECT 1 FROM support_messages WHERE conversation_id=@support);
INSERT INTO support_conversation_events (conversation_id,actor_user_id,event_type,new_status,note,created_at)
SELECT @support,@player,'CREATED','OPEN','Dữ liệu demo SportHub SHLOCAL24',@now
WHERE NOT EXISTS (SELECT 1 FROM support_conversation_events WHERE conversation_id=@support AND event_type='CREATED');

SET @term_start = TIMESTAMP(DATE_FORMAT(@today - INTERVAL 1 MONTH,'%Y-%m-01'));
SET @term_end = @term_start + INTERVAL 12 MONTH;
SET @terms = 'Hợp đồng mô phỏng SportHub SHLOCAL24';
INSERT INTO platform_plans (code,name,fee_amount,billing_cycle,currency,is_active,terms,terms_version,terms_hash,
                            max_venues,max_staff)
SELECT 'SHLOCAL24','[Demo] Gói vận hành sân',500000,'MONTHLY','VND',TRUE,@terms,'demo-v1',SHA2(@terms,256),NULL,5
WHERE NOT EXISTS (SELECT 1 FROM platform_plans WHERE code='SHLOCAL24');
SET @plan = (SELECT id FROM platform_plans WHERE code='SHLOCAL24');

INSERT INTO owner_platform_contracts (owner_user_id,plan_id,term_start_at,term_end_at,agreed_fee,currency,
    billing_cycle,status,owner_accepted_at,approved_by_admin_id,admin_approved_at,
    terms_snapshot,terms_version,terms_hash,terms_accepted_at,max_venues,max_staff,plan_name_snapshot)
SELECT @owner,p.id,@term_start,@term_end,p.fee_amount,p.currency,p.billing_cycle,'ACTIVE',@term_start,@admin,
       @term_start,p.terms,p.terms_version,p.terms_hash,@term_start,p.max_venues,p.max_staff,p.name
FROM platform_plans p WHERE p.id=@plan
  AND NOT EXISTS (SELECT 1 FROM owner_platform_contracts c WHERE c.owner_user_id=@owner
                  AND c.status IN ('PENDING_APPROVAL','PENDING_PAYMENT','ACTIVE') AND c.term_end_at>@now);
SET @owner_contract = (SELECT MIN(id) FROM owner_platform_contracts WHERE owner_user_id=@owner AND plan_id=@plan);
INSERT INTO platform_invoices (contract_id,period_start_at,period_end_at,amount_due,status,due_at,transfer_reference)
SELECT @owner_contract,term_start_at,term_start_at + INTERVAL 1 MONTH,agreed_fee,'PAID',term_start_at,'SHLOCAL24-INVOICE'
FROM owner_platform_contracts WHERE id=@owner_contract
  AND NOT EXISTS (SELECT 1 FROM platform_invoices WHERE contract_id=@owner_contract);
INSERT INTO platform_payments (invoice_id,amount,currency,provider_ref,verified_by,verified_at)
SELECT i.id,i.amount_due,'VND','SHLOCAL24-PLAN-PAYMENT',@admin,i.period_start_at
FROM platform_invoices i WHERE i.transfer_reference='SHLOCAL24-INVOICE'
  AND NOT EXISTS (SELECT 1 FROM platform_payments p WHERE p.invoice_id=i.id);

INSERT INTO owner_staff_contracts (owner_user_id,staff_user_id,start_at,end_at,agreed_rate,currency,terms,status,
                                  owner_signed_at,staff_signed_at,owner_activated_at)
SELECT @owner,@staff,@term_start,@term_end,3000000,'VND',@terms,'ACTIVE',@term_start,@term_start,@term_start
WHERE NOT EXISTS (SELECT 1 FROM owner_staff_contracts WHERE staff_user_id=@staff AND (status='ACTIVE' OR terms=@terms));
SET @staff_contract = (SELECT MIN(id) FROM owner_staff_contracts WHERE owner_user_id=@owner AND staff_user_id=@staff
                       AND status='ACTIVE' AND start_at<=@now AND end_at>@now);
INSERT INTO venue_staff_assignments (venue_id,user_id,is_active,assigned_at,staff_contract_id)
SELECT @venue,@staff,1,@now,@staff_contract FROM DUAL WHERE @staff_contract IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM venue_staff_assignments WHERE venue_id=@venue AND user_id=@staff);

INSERT INTO support_contact_grants (customer_id,operator_id,venue_id,staff_contract_id,granted_by,reason,created_at)
SELECT @player,@staff,@venue,@staff_contract,@owner,'Phạm vi hỗ trợ sân demo',@now FROM DUAL
WHERE @staff_contract IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM support_contact_grants WHERE customer_id=@player AND operator_id=@staff
                  AND venue_id=@venue AND staff_contract_id=@staff_contract);

INSERT INTO staff_payroll_periods (staff_contract_id,period_start_at,period_end_at,gross_amount,adjustment_amount,
                                  net_amount,due_at,finalized_by,finalized_at)
SELECT id,start_at,start_at + INTERVAL 1 MONTH,agreed_rate,0,agreed_rate,start_at + INTERVAL 1 MONTH,
       @owner,start_at + INTERVAL 1 MONTH
FROM owner_staff_contracts WHERE id=@staff_contract AND terms=@terms
  AND NOT EXISTS (SELECT 1 FROM staff_payroll_periods WHERE staff_contract_id=@staff_contract);
INSERT INTO staff_salary_payments (payroll_period_id,amount,external_ref,verified_by,verified_at)
SELECT id,net_amount,'SHLOCAL24-SALARY-PAYMENT',@owner,due_at FROM staff_payroll_periods
WHERE staff_contract_id=@staff_contract AND period_start_at=(SELECT start_at FROM owner_staff_contracts WHERE id=@staff_contract AND terms=@terms)
  AND NOT EXISTS (SELECT 1 FROM staff_salary_payments WHERE external_ref='SHLOCAL24-SALARY-PAYMENT');
INSERT INTO staff_salary_receipt_events (payment_id,staff_user_id,status,note,occurred_at)
SELECT p.id,@staff,'CONFIRMED','Đã nhận khoản thanh toán mô phỏng',p.verified_at
FROM staff_salary_payments p WHERE p.external_ref='SHLOCAL24-SALARY-PAYMENT'
  AND NOT EXISTS (SELECT 1 FROM staff_salary_receipt_events e WHERE e.payment_id=p.id AND e.status='CONFIRMED');
