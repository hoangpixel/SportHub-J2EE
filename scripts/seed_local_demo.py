"""Load the SportHub V24 demo data into the local development DB selected in .env."""
import argparse
import csv
import os
import re
import subprocess
from decimal import Decimal
from pathlib import Path
from urllib.parse import urlsplit


ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "docs" / "database" / "dev-seeds"


def mysql_text(value, limit):
    if len(value) > limit:
        raise ValueError(f"Catalog value exceeds {limit} characters")
    return "CONVERT(X'" + value.encode("utf-8").hex() + "' USING utf8mb4)"


def catalog_sql():
    rows = []
    identifiers = set()
    with (DATA / "hcm-football-osm.tsv").open(encoding="utf-8", newline="") as source:
        for row in csv.DictReader(source, delimiter="\t"):
            identifier = row["osm_id"]
            if not re.fullmatch(r"(?:node|way|relation)/[1-9][0-9]*", identifier) or identifier in identifiers:
                raise ValueError(f"Invalid or duplicate OSM identifier {identifier}")
            identifiers.add(identifier)
            latitude, longitude = Decimal(row["latitude"]), Decimal(row["longitude"])
            if not (8.5 <= latitude <= 12 and 105.5 <= longitude <= 108):
                raise ValueError(f"Coordinates outside the catalog extent for {identifier}")
            fields = (
                mysql_text(identifier, 30), mysql_text(row["name"], 200),
                mysql_text(row["address"], 255), mysql_text(row["ward"], 100),
                str(latitude), str(longitude),
            )
            rows.append("(" + ", ".join(fields) + ")")
    if not rows:
        raise ValueError("Empty OSM catalog")
    return """
CREATE TEMPORARY TABLE demo_osm (
    osm_id VARCHAR(30) PRIMARY KEY, name VARCHAR(200) NOT NULL, address VARCHAR(255) NOT NULL,
    ward VARCHAR(100) NOT NULL, latitude DECIMAL(10,7) NOT NULL, longitude DECIMAL(10,7) NOT NULL
);
INSERT INTO demo_osm VALUES
""" + ",\n".join(rows) + ";\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mysql", default="mysql.exe" if os.name == "nt" else "mysql")
    parser.add_argument("--dry-run", action="store_true", help="Check the inserts in a transaction and roll back")
    args = parser.parse_args()
    config = dict(
        line.split("=", 1) for line in (ROOT / "sporthub-api" / ".env").read_text(encoding="utf-8-sig").splitlines()
        if line.startswith(("DB_URL=", "DB_USERNAME=", "DB_PASSWORD="))
    )
    database = urlsplit(config["DB_URL"].removeprefix("jdbc:"))
    schema = database.path.removeprefix("/")
    if (database.scheme != "mysql" or database.hostname not in {"localhost", "127.0.0.1", "::1"}
            or database.username or not re.fullmatch(r"sporthub_dev_[a-z0-9_]+", schema)):
        parser.error("The configured MySQL database must be a local sporthub_dev_* schema")
    sql = catalog_sql() + (DATA / "sporthub-local-demo.sql").read_text(encoding="utf-8")
    sql += "\nROLLBACK;\n" if args.dry_run else "\nCOMMIT;\n"
    command = [
        args.mysql, "--no-defaults", "--protocol=TCP", f"--host={database.hostname}",
        f"--port={database.port or 3306}", f"--user={config['DB_USERNAME']}", f"--database={schema}",
        "--default-character-set=utf8mb4", "--batch", "--raw",
    ]
    environment = {**os.environ, "MYSQL_PWD": config["DB_PASSWORD"]}
    subprocess.run(command, input=sql.encode("utf-8"), env=environment, check=True)
    print(f"{'Checked and rolled back' if args.dry_run else 'Committed'} demo data in {schema}.")


if __name__ == "__main__":
    main()
