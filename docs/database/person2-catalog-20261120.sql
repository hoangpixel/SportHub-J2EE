DELIMITER $$
CREATE PROCEDURE p2_catalog_20261120_column(IN table_name_arg VARCHAR(64), IN column_name_arg VARCHAR(64), IN definition_arg VARCHAR(255), IN required_arg BOOLEAN)
BEGIN
    DECLARE error_message VARCHAR(128);
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = table_name_arg AND column_name = column_name_arg) THEN
        IF required_arg THEN
            SET @p2_sql = CONCAT('SELECT EXISTS(SELECT 1 FROM `', table_name_arg, '` LIMIT 1) INTO @p2_has_rows');
            PREPARE p2_statement FROM @p2_sql;
            EXECUTE p2_statement;
            DEALLOCATE PREPARE p2_statement;
            IF @p2_has_rows THEN
                SET error_message = CONCAT('Manual backfill required before adding ', table_name_arg, '.', column_name_arg);
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = error_message;
            END IF;
        END IF;
        SET @p2_sql = CONCAT('ALTER TABLE `', table_name_arg, '` ADD COLUMN `', column_name_arg, '` ', definition_arg);
        PREPARE p2_statement FROM @p2_sql;
        EXECUTE p2_statement;
        DEALLOCATE PREPARE p2_statement;
    END IF;
END$$
CREATE PROCEDURE p2_catalog_20261120_index(IN table_name_arg VARCHAR(64), IN index_name_arg VARCHAR(64), IN columns_arg VARCHAR(255), IN unique_arg BOOLEAN)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.statistics
        WHERE table_schema = DATABASE() AND table_name = table_name_arg
          AND (NOT unique_arg OR non_unique = 0)
        GROUP BY index_name
        HAVING GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ',') = columns_arg
           AND SUM(sub_part IS NOT NULL) = 0
    ) THEN
        SET @p2_sql = CONCAT('ALTER TABLE `', table_name_arg, '` ADD ', IF(unique_arg, 'UNIQUE ', ''),
            'INDEX `', index_name_arg, '` (', columns_arg, ')');
        PREPARE p2_statement FROM @p2_sql;
        EXECUTE p2_statement;
        DEALLOCATE PREPARE p2_statement;
    END IF;
END$$
CREATE PROCEDURE p2_catalog_20261120_fk(IN table_name_arg VARCHAR(64), IN column_name_arg VARCHAR(64), IN parent_arg VARCHAR(64), IN constraint_arg VARCHAR(64))
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.key_column_usage
        WHERE constraint_schema = DATABASE() AND table_name = table_name_arg AND column_name = column_name_arg
          AND referenced_table_schema = DATABASE() AND referenced_table_name = parent_arg AND referenced_column_name = 'id') THEN
        SET @p2_sql = CONCAT('ALTER TABLE `', table_name_arg, '` ADD CONSTRAINT `', constraint_arg,
            '` FOREIGN KEY (`', column_name_arg, '`) REFERENCES `', parent_arg, '` (id)');
        PREPARE p2_statement FROM @p2_sql;
        EXECUTE p2_statement;
        DEALLOCATE PREPARE p2_statement;
    END IF;
END$$
CREATE PROCEDURE p2_catalog_20261120_apply()
BEGIN
    IF DATABASE() IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Select the intended database explicitly before migration';
    END IF;
    IF (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name IN ('users', 'sports') AND table_type = 'BASE TABLE') <> 2 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Prerequisite users and sports tables must already exist';
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = DATABASE()
        AND table_name IN ('users', 'sports', 'venues', 'courts', 'court_schedules', 'time_slots', 'court_prices')
        AND (engine <> 'InnoDB' OR table_type <> 'BASE TABLE')) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Expected InnoDB base tables; migration never changes the storage engine';
    END IF;

    CREATE TABLE IF NOT EXISTS venues (
        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
        owner_id BIGINT NOT NULL,
        name VARCHAR(200) NOT NULL,
        description TEXT NULL,
        image_url VARCHAR(500) NULL,
        address VARCHAR(255) NOT NULL,
        ward VARCHAR(100) NULL,
        district VARCHAR(100) NULL,
        city VARCHAR(100) NULL,
        latitude DECIMAL(10,7) NULL,
        longitude DECIMAL(10,7) NULL,
        phone VARCHAR(20) NULL,
        open_time TIME(6) NULL,
        close_time TIME(6) NULL,
        status VARCHAR(30) NULL,
        created_at DATETIME(6) NULL,
        updated_at DATETIME(6) NULL
    ) ENGINE=InnoDB;

    CREATE TABLE IF NOT EXISTS courts (
        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
        venue_id BIGINT NOT NULL,
        sport_id BIGINT NOT NULL,
        name VARCHAR(150) NOT NULL,
        description TEXT NULL,
        image_url VARCHAR(500) NULL,
        court_type VARCHAR(100) NULL,
        capacity INT NULL,
        price_per_hour DECIMAL(12,2) NOT NULL,
        peak_price_per_hour DECIMAL(12,2) NULL,
        peak_start_time TIME(6) NULL,
        peak_end_time TIME(6) NULL,
        status VARCHAR(30) NULL,
        created_at DATETIME(6) NULL,
        updated_at DATETIME(6) NULL
    ) ENGINE=InnoDB;

    CREATE TABLE IF NOT EXISTS court_schedules (
        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
        court_id BIGINT NOT NULL,
        day_of_week INT NOT NULL,
        open_time TIME(6) NOT NULL,
        close_time TIME(6) NOT NULL,
        is_active BIT(1) NULL,
        available BIT(1) NOT NULL,
        created_at DATETIME(6) NULL,
        updated_at DATETIME(6) NULL
    ) ENGINE=InnoDB;

    CREATE TABLE IF NOT EXISTS time_slots (
        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
        start_time TIME(6) NOT NULL,
        end_time TIME(6) NOT NULL,
        status VARCHAR(30) NULL
    ) ENGINE=InnoDB;

    CREATE TABLE IF NOT EXISTS court_prices (
        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
        court_id BIGINT NOT NULL,
        time_slot_id BIGINT NOT NULL,
        day_of_week INT NULL,
        price DECIMAL(12,2) NOT NULL,
        effective_from DATE NULL,
        effective_to DATE NULL,
        status VARCHAR(30) NULL,
        created_at DATETIME(6) NULL,
        updated_at DATETIME(6) NULL
    ) ENGINE=InnoDB;
    CALL p2_catalog_20261120_column('venues', 'id', 'BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY', TRUE);
    CALL p2_catalog_20261120_column('venues', 'owner_id', 'BIGINT NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('venues', 'name', 'VARCHAR(200) NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('venues', 'description', 'TEXT NULL', FALSE);
    CALL p2_catalog_20261120_column('venues', 'image_url', 'VARCHAR(500) NULL', FALSE);
    CALL p2_catalog_20261120_column('venues', 'address', 'VARCHAR(255) NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('venues', 'ward', 'VARCHAR(100) NULL', FALSE);
    CALL p2_catalog_20261120_column('venues', 'district', 'VARCHAR(100) NULL', FALSE);
    CALL p2_catalog_20261120_column('venues', 'city', 'VARCHAR(100) NULL', FALSE);
    CALL p2_catalog_20261120_column('venues', 'latitude', 'DECIMAL(10,7) NULL', FALSE);
    CALL p2_catalog_20261120_column('venues', 'longitude', 'DECIMAL(10,7) NULL', FALSE);
    CALL p2_catalog_20261120_column('venues', 'phone', 'VARCHAR(20) NULL', FALSE);
    CALL p2_catalog_20261120_column('venues', 'open_time', 'TIME(6) NULL', FALSE);
    CALL p2_catalog_20261120_column('venues', 'close_time', 'TIME(6) NULL', FALSE);
    CALL p2_catalog_20261120_column('venues', 'status', 'VARCHAR(30) NULL', FALSE);
    CALL p2_catalog_20261120_column('venues', 'created_at', 'DATETIME(6) NULL', FALSE);
    CALL p2_catalog_20261120_column('venues', 'updated_at', 'DATETIME(6) NULL', FALSE);
    CALL p2_catalog_20261120_column('courts', 'id', 'BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY', TRUE);
    CALL p2_catalog_20261120_column('courts', 'venue_id', 'BIGINT NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('courts', 'sport_id', 'BIGINT NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('courts', 'name', 'VARCHAR(150) NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('courts', 'description', 'TEXT NULL', FALSE);
    CALL p2_catalog_20261120_column('courts', 'image_url', 'VARCHAR(500) NULL', FALSE);
    CALL p2_catalog_20261120_column('courts', 'court_type', 'VARCHAR(100) NULL', FALSE);
    CALL p2_catalog_20261120_column('courts', 'capacity', 'INT NULL', FALSE);
    CALL p2_catalog_20261120_column('courts', 'price_per_hour', 'DECIMAL(12,2) NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('courts', 'peak_price_per_hour', 'DECIMAL(12,2) NULL', FALSE);
    CALL p2_catalog_20261120_column('courts', 'peak_start_time', 'TIME(6) NULL', FALSE);
    CALL p2_catalog_20261120_column('courts', 'peak_end_time', 'TIME(6) NULL', FALSE);
    CALL p2_catalog_20261120_column('courts', 'status', 'VARCHAR(30) NULL', FALSE);
    CALL p2_catalog_20261120_column('courts', 'created_at', 'DATETIME(6) NULL', FALSE);
    CALL p2_catalog_20261120_column('courts', 'updated_at', 'DATETIME(6) NULL', FALSE);
    CALL p2_catalog_20261120_column('court_schedules', 'id', 'BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY', TRUE);
    CALL p2_catalog_20261120_column('court_schedules', 'court_id', 'BIGINT NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('court_schedules', 'day_of_week', 'INT NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('court_schedules', 'open_time', 'TIME(6) NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('court_schedules', 'close_time', 'TIME(6) NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('court_schedules', 'is_active', 'BIT(1) NULL', FALSE);
    CALL p2_catalog_20261120_column('court_schedules', 'created_at', 'DATETIME(6) NULL', FALSE);
    CALL p2_catalog_20261120_column('court_schedules', 'updated_at', 'DATETIME(6) NULL', FALSE);
    CALL p2_catalog_20261120_column('time_slots', 'id', 'BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY', TRUE);
    CALL p2_catalog_20261120_column('time_slots', 'start_time', 'TIME(6) NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('time_slots', 'end_time', 'TIME(6) NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('time_slots', 'status', 'VARCHAR(30) NULL', FALSE);
    CALL p2_catalog_20261120_column('court_prices', 'id', 'BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY', TRUE);
    CALL p2_catalog_20261120_column('court_prices', 'court_id', 'BIGINT NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('court_prices', 'time_slot_id', 'BIGINT NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('court_prices', 'day_of_week', 'INT NULL', FALSE);
    CALL p2_catalog_20261120_column('court_prices', 'price', 'DECIMAL(12,2) NOT NULL', TRUE);
    CALL p2_catalog_20261120_column('court_prices', 'effective_from', 'DATE NULL', FALSE);
    CALL p2_catalog_20261120_column('court_prices', 'effective_to', 'DATE NULL', FALSE);
    CALL p2_catalog_20261120_column('court_prices', 'status', 'VARCHAR(30) NULL', FALSE);
    CALL p2_catalog_20261120_column('court_prices', 'created_at', 'DATETIME(6) NULL', FALSE);
    CALL p2_catalog_20261120_column('court_prices', 'updated_at', 'DATETIME(6) NULL', FALSE);

    CALL p2_catalog_20261120_column('court_schedules', 'available', 'BIT(1) NULL', FALSE);
    UPDATE court_schedules SET available = COALESCE(is_active, TRUE) WHERE available IS NULL;
    UPDATE court_schedules SET is_active = available WHERE is_active IS NULL;
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'court_schedules' AND column_name = 'available' AND is_nullable = 'YES') THEN
        ALTER TABLE court_schedules MODIFY COLUMN available BIT(1) NOT NULL;
    END IF;

    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'courts' AND column_name = 'name' AND data_type = 'varchar' AND character_maximum_length < 150) THEN
        ALTER TABLE courts MODIFY COLUMN name VARCHAR(150) NOT NULL;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'courts' AND column_name = 'description' AND data_type IN ('varchar', 'tinytext')) THEN
        ALTER TABLE courts MODIFY COLUMN description TEXT NULL;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'venues' AND column_name = 'description' AND data_type IN ('varchar', 'tinytext')) THEN
        ALTER TABLE venues MODIFY COLUMN description TEXT NULL;
    END IF;

    IF EXISTS (SELECT 1 FROM court_schedules GROUP BY court_id, day_of_week HAVING COUNT(*) > 1) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Duplicate court/day schedules: resolve explicitly; no rows were deleted';
    END IF;
    IF EXISTS (SELECT 1 FROM time_slots GROUP BY start_time, end_time HAVING COUNT(*) > 1) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Duplicate time-slot ranges: resolve references explicitly; no rows were deleted';
    END IF;
    CALL p2_catalog_20261120_index('court_schedules', 'uk_court_schedules_court_day', 'court_id,day_of_week', TRUE);
    CALL p2_catalog_20261120_index('time_slots', 'uk_time_slots_start_end', 'start_time,end_time', TRUE);
    CALL p2_catalog_20261120_index('courts', 'idx_courts_venue', 'venue_id', FALSE);
    CALL p2_catalog_20261120_index('courts', 'idx_courts_sport', 'sport_id', FALSE);
    CALL p2_catalog_20261120_index('court_prices', 'idx_court_prices_court', 'court_id', FALSE);
    CALL p2_catalog_20261120_index('court_prices', 'idx_court_prices_time_slot', 'time_slot_id', FALSE);
    CALL p2_catalog_20261120_fk('venues', 'owner_id', 'users', 'fk_p2_venues_owner');
    CALL p2_catalog_20261120_fk('courts', 'venue_id', 'venues', 'fk_p2_courts_venue');
    CALL p2_catalog_20261120_fk('courts', 'sport_id', 'sports', 'fk_p2_courts_sport');
    CALL p2_catalog_20261120_fk('court_schedules', 'court_id', 'courts', 'fk_p2_schedules_court');
    CALL p2_catalog_20261120_fk('court_prices', 'court_id', 'courts', 'fk_p2_prices_court');
    CALL p2_catalog_20261120_fk('court_prices', 'time_slot_id', 'time_slots', 'fk_p2_prices_slot');
END$$
DELIMITER ;
CALL p2_catalog_20261120_apply();
DROP PROCEDURE p2_catalog_20261120_apply;
DROP PROCEDURE p2_catalog_20261120_fk;
DROP PROCEDURE p2_catalog_20261120_index;
DROP PROCEDURE p2_catalog_20261120_column;
