CREATE TABLE users (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(50) NOT NULL UNIQUE,
  email VARCHAR(100) NOT NULL UNIQUE,
  password_hash VARCHAR(255) NOT NULL,
  status VARCHAR(20) NOT NULL
);
INSERT INTO users(username,email,password_hash,status)
VALUES ('legacyfixture','legacy@example.invalid','existing-password-hash','ACTIVE');
