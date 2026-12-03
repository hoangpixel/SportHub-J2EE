"""Create season and tournament records through the running local SportHub API."""
import argparse
import csv
from datetime import datetime, timedelta, timezone
from http.client import RemoteDisconnected
from io import StringIO
import json
from pathlib import Path
from time import monotonic, sleep
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import Request, urlopen
from uuid import UUID, uuid5

ROOT = Path(__file__).resolve().parents[1]
API = "http://localhost:8080/api"
NAMESPACE = UUID("f24d0000-0000-4000-8000-000000000024")
HCM = timezone(timedelta(hours=7))


class LocalConnectionInterrupted(RuntimeError):
    pass


class ResultNeedsReconciliation(RuntimeError):
    pass


def request(path, token=None, *, method=None, csv_payload=None, attempts=6, **body):
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    data = None
    if csv_payload is not None:
        headers["Content-Type"] = "text/csv; charset=utf-8"
        data = csv_payload.encode("utf-8")
    elif body:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode("utf-8")
    for attempt in range(attempts):
        try:
            with urlopen(Request(API + path, data, headers, method=method), timeout=90) as response:
                return json.load(response)
        except HTTPError as error:
            detail = ""
            if path != "/auth/login":
                try:
                    payload = json.load(error)
                    detail = payload.get("code") or payload.get("message", "")
                except (ValueError, AttributeError):
                    pass
            if error.code == 500 and detail == "RESULT_V2_FAILED_RECONCILE_ORIGINAL_COMMAND":
                raise ResultNeedsReconciliation(f"{path}: {detail}") from None
            raise SystemExit(f"{path}: HTTP {error.code} {detail}".strip()) from None
        except (URLError, RemoteDisconnected, ConnectionResetError, TimeoutError):
            if attempt == attempts - 1:
                raise LocalConnectionInterrupted(f"{path}: local backend connection interrupted") from None
            sleep(1)


def command(label):
    return str(UUID(bytes=uuid5(NAMESPACE, label).bytes, version=4))


def only(rows):
    if len(rows) != 1:
        raise SystemExit(f"Expected one demo object, found {len(rows)}")
    return rows[0]


def await_batch(job_id, admin):
    deadline = monotonic() + 30
    while monotonic() < deadline:
        job = request(f"/admin/batch/jobs/{job_id}", admin)
        if job["status"] == "COMPLETED":
            return job
        if job["status"] not in {"STARTING", "STARTED"} or job["reconciliationRequired"]:
            raise SystemExit(f"Batch job {job_id} requires review: {job['status']}")
        sleep(0.5)
    raise SystemExit(f"Batch job {job_id} is still running")


def record_result(path, admin, result_command, **scores_and_players):
    try:
        request(f"{path}/result-v2", admin, attempts=1, commandId=result_command, expectedVersion=3,
                **scores_and_players)
    except (LocalConnectionInterrupted, ResultNeedsReconciliation):
        deadline = monotonic() + 150
        while monotonic() < deadline:
            result = request(f"{path}/result-v2", admin, attempts=1)
            if result["status"] == "COMPLETED":
                if result["lastCommandId"] == result_command:
                    return
                break
            sleep(3)
        raise


def seed_batch(venue, football_id, admin):
    job = request("/admin/batch/SPORT/export", admin, commandId=command("export-sports"),
                  filters={}, columns=["name", "status"])
    await_batch(job["id"], admin)
    import_command = command("import-demo-court")
    imports = request("/admin/batch/jobs?resource=COURT", admin)
    prior = next((row for row in imports if row["commandId"] == import_command), None)
    if prior is None:
        content = StringIO()
        writer = csv.writer(content)
        writer.writerow(request("/admin/batch/COURT/configuration", admin)["importColumns"])
        writer.writerow([venue["id"], football_id, "[Demo] Sân tập nhập CSV", "5 người", 10, 160000, 190000,
                         "17:00", "21:00", "Sân tập giả lập của SportHub"])
        preview = request("/admin/batch/COURT/preview", admin, csv_payload=content.getvalue())
        if preview["valid"] != 1:
            raise SystemExit(f"Invalid demo court import preview: {preview['errors']}")
        prior = request("/admin/batch/COURT/import", admin, commandId=import_command,
                        previewToken=preview["token"], digest=preview["digest"])
    completed = await_batch(prior["id"], admin)
    if completed["success"] != 1:
        raise SystemExit(f"Demo court batch {prior['id']} did not import one row")
    print(f"Sport export {job['id']} and court import {prior['id']} completed.", flush=True)


def playoff_fixture(admin, password, football_id, venue_id, court_id, utc_day):
    event = request(
        "/admin/tournaments", admin, commandId=command("playoff-create"),
        tournament={
            "name": "[Demo] Giải bóng đá vòng bảng và loại trực tiếp",
            "description": "Kịch bản mô phỏng vòng bảng và vòng loại trực tiếp SportHub SHLOCAL24",
            "sportId": football_id, "registrationStart": str(utc_day - timedelta(days=1)),
            "registrationEnd": str(utc_day), "startDate": str(utc_day),
            "endDate": str(utc_day + timedelta(days=20)), "maxTeams": 6, "bracketType": "SINGLE_ELIMINATION",
            "options": {"fourTeams": "RoundRobin", "twelveTeams": "ThreeGroups", "hasFinal": True,
                        "hasThirdPlace": False, "tieBreaker": "H2hFirst"},
            "ranked": False, "minPlayersPerTeam": 1, "maxPlayersPerTeam": 5, "breakDurationMinutes": 10,
            "location": {"venueId": venue_id, "defaultCourtId": court_id},
        },
    )
    event_id = event["id"]
    registrations = f"/workflows/v2/tournaments/{event_id}"
    operations = request(f"/admin/tournaments/{event_id}/operations", admin)
    needs_registration = operations["status"] == "UPCOMING"
    members = {}
    for index in range(1, 7):
        owner_name = f"user{index:02}"
        owner = request("/auth/login", username=owner_name, password=password)["accessToken"]
        player = request("/auth/login", username=f"user{index+8:02}", password=password)
        name = f"[Demo] Football {owner_name}"
        rows = [row for row in request("/teams/me", owner)["content"] if row["name"] == name]
        team = only(rows) if rows else request("/teams", owner, sportId=football_id, name=name,
                                              description="Đội giao hữu SportHub SHLOCAL24")
        team_id, player_id = team["id"], player["userId"]
        if needs_registration:
            membership = f"/teams/{team_id}/memberships/{player_id}"
            request(f"{membership}/invite", owner, commandId=command(f"playoff-invite-{index}"),
                    invitationGeneration=0, expectedVersion=0)
            request(f"{membership}/accept", player["accessToken"], commandId=command(f"playoff-accept-{index}"),
                    invitationGeneration=1, expectedVersion=1)
            submitted = request(f"{registrations}/registrations", owner, commandId=command(f"playoff-submit-{index}"),
                                teamId=str(team_id), memberUserIds=[str(player_id)])
            request(f"{registrations}/registrations/{submitted['registrationId']}/approve", admin,
                    commandId=command(f"playoff-approve-{index}"), expectedVersion="1")
        members[str(team_id)] = player_id
    if needs_registration:
        request(f"{registrations}/registration-close", admin, commandId=command("playoff-close"), expectedVersion="1")
        request(f"/admin/tournaments/{event_id}/start", admin, commandId=command("playoff-start"), expectedVersion="1")
    competition = request(f"/tournaments/{event_id}/competition", admin)
    players = {entry["entryId"]: members[entry["teamId"]] for entry in competition["entries"]}
    matches = [match for round_info in competition["rounds"] if round_info["kind"] == "GROUP"
               for match in round_info["matches"]]
    for index, match in enumerate(matches):
        match_id = match["id"]
        path = f"/admin/tournaments/{event_id}/matches/{match_id}"
        start = datetime.combine(utc_day + timedelta(days=7 + index // 2), datetime.min.time(), HCM)
        start = start.replace(hour=9 + 2 * (index % 2)).astimezone(timezone.utc)
        end = start + timedelta(minutes=90)
        result_command = command(f"playoff-result-{match_id}")
        if match["status"] == "COMPLETED":
            if (match["homeScore"], match["awayScore"]) != (2, index % 2):
                raise SystemExit(f"Playoff fixture {match_id} already has a different result")
            continue
        request(f"{path}/schedule-v2", admin, commandId=command(f"playoff-schedule-{match_id}"),
                expectedVersion=1, courtId=court_id, start=start.isoformat(), end=end.isoformat())
        request(f"{path}/start-v2", admin, commandId=command(f"playoff-match-start-{match_id}"), expectedVersion=2)
        request(f"{path}/fair-play-attestation", admin, commandId=command(f"playoff-fair-play-{match_id}"),
                expectedVersion=3, homeFairPlay=0, awayFairPlay=-1)
        record_result(path, admin, result_command, homeScore=2, awayScore=index % 2,
                      team1Players=[players[match["homeEntryId"]]], team2Players=[players[match["awayEntryId"]]])
    print(f"Playoff tournament {event_id} completed its group stage.", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--confirm-local-demo", action="store_true")
    operation = parser.add_mutually_exclusive_group()
    operation.add_argument("--batch-only", action="store_true", help="Resume the catalog export and court import")
    operation.add_argument("--playoffs-only", action="store_true", help="Seed the group-to-playoffs example")
    args = parser.parse_args()
    if not args.confirm_local_demo:
        parser.error("Use --confirm-local-demo with the backend connected to the seeded local dev database")

    password = next(
        line.split("=", 1)[1] for line in (ROOT / "sporthub-api" / ".env").read_text(encoding="utf-8-sig").splitlines()
        if line.startswith("DEVELOPMENT_DEMO_SHARED_PASSWORD=")
    )
    venue = only([
        row for row in request("/venues?" + urlencode({"keyword": "[Demo] Sân SportHub TP.HCM"}))["content"]
        if row["description"] == "Dữ liệu demo SportHub SHLOCAL24"
    ])
    date_value = datetime.fromisoformat(venue["createdAt"]).replace(tzinfo=timezone.utc)
    seed_day = date_value.astimezone(HCM).date()
    utc_day = date_value.date()
    admin = request("/auth/login", username="admin01", password=password)["accessToken"]
    sports = request("/sports?size=100")["content"]
    football = only([sport for sport in sports if sport["name"] == "Football"])
    football_id = football["id"]
    if args.batch_only:
        seed_batch(venue, football_id, admin)
        return
    workflow = "/workflows/v2"
    if not request(workflow + "/capabilities", admin)["available"]:
        raise SystemExit("Season and registration runtime is unavailable on localhost:8080")

    for sport in sports:
        if sport["status"] != "ACTIVE":
            continue
        sport_id = sport["id"]
        path = f"{workflow}/sports/{sport_id}/seasons"
        current = sport_id == football_id
        start = utc_day + timedelta(days=-1 if current else 7)
        end = utc_day + timedelta(days=90)
        receipt = request(
            path, admin, commandId=command(f"season-{sport_id}"), number=1,
            name=f"[Demo] Mùa {sport['name']}", startAt=f"{start}T00:00:00Z", endAt=f"{end}T00:00:00Z",
        )
        if current:
            request(f"{path}/{receipt['seasonId']}/activate", admin,
                    commandId=command("activate-football"), expectedVersion=1)
    print("Demo seasons created and football baseline activated.", flush=True)

    court_id = only([
        row for row in request(f"/courts?venueId={venue['id']}")["content"] if row["name"] == "Sân bóng 5 người"
    ])["id"]
    if args.playoffs_only:
        playoff_fixture(admin, password, football_id, venue["id"], court_id, utc_day)
        return
    event = request(
        "/admin/tournaments", admin, commandId=command("tournament-create"),
        tournament={
            "name": "[Demo] Giải bóng đá SportHub TP.HCM",
            "description": "Giải xếp hạng mô phỏng SportHub SHLOCAL24",
            "sportId": football_id, "registrationStart": str(utc_day - timedelta(days=1)),
            "registrationEnd": str(utc_day), "startDate": str(utc_day),
            "endDate": str(utc_day + timedelta(days=14)), "maxTeams": 4, "bracketType": "SINGLE_ELIMINATION",
            "options": {"fourTeams": "RoundRobin", "twelveTeams": "ThreeGroups", "hasFinal": True,
                        "hasThirdPlace": False, "tieBreaker": "H2hFirst"},
            "ranked": True, "minPlayersPerTeam": 1, "maxPlayersPerTeam": 5, "breakDurationMinutes": 10,
            "location": {"venueId": venue["id"], "defaultCourtId": court_id},
        },
    )
    event_id = event["id"]
    registrations = f"{workflow}/tournaments/{event_id}"
    player_by_team = {}
    for index in range(1, 5):
        owner_name = f"user{index:02}"
        owner = request("/auth/login", username=owner_name, password=password)["accessToken"]
        player = request("/auth/login", username=f"user{index+4:02}", password=password)
        player_id = player["userId"]
        team_id = only([
            row for row in request("/teams/me", owner)["content"]
            if row["name"] == f"[Demo] Football {owner_name}"
        ])["id"]
        membership = f"/teams/{team_id}/memberships/{player_id}"
        request(f"{membership}/invite", owner, commandId=command(f"invite-{index}"),
                invitationGeneration=0, expectedVersion=0)
        request(f"{membership}/accept", player["accessToken"], commandId=command(f"accept-{index}"),
                invitationGeneration=1, expectedVersion=1)
        receipt = request(f"{registrations}/registrations", owner, commandId=command(f"submit-{index}"),
                          teamId=str(team_id), memberUserIds=[str(player_id)])
        request(f"{registrations}/registrations/{receipt['registrationId']}/approve", admin,
                commandId=command(f"approve-{index}"), expectedVersion="1")
        player_by_team[str(team_id)] = player_id
    request(f"{registrations}/registration-close", admin, commandId=command("close-registration"), expectedVersion="1")
    structure = request(f"/admin/tournaments/{event_id}/start", admin,
                        commandId=command("start-tournament"), expectedVersion="1")
    print(f"Tournament {event_id} started, with {len(structure['fixtures'])} fixtures.", flush=True)
    first_day = seed_day + timedelta(days=1)
    for fixture in structure["fixtures"]:
        match_id = fixture["id"]
        match_day = first_day + timedelta(days=int(fixture["round"]) - 1)
        start = datetime.combine(match_day, datetime.min.time(), HCM).replace(hour=7 + 2 * int(fixture["matchNumber"]))
        end = start + timedelta(minutes=90)
        start, end = (instant.astimezone(timezone.utc).isoformat().replace("+00:00", "Z") for instant in (start, end))
        request(f"/admin/tournaments/{event_id}/matches/{match_id}/schedule-v2", admin,
                commandId=command(f"match-schedule-{match_id}"), expectedVersion=1, courtId=court_id, start=start, end=end)
    print("Demo fixtures scheduled.", flush=True)

    competition = request(f"/tournaments/{event_id}/competition", admin)
    first_match = competition["rounds"][0]["matches"][0]
    player_by_entry = {
        entry["entryId"]: player_by_team[entry["teamId"]] for entry in competition["entries"]
    }
    match_path = f"/admin/tournaments/{event_id}/matches/{first_match['id']}"
    result = request(f"{match_path}/result-v2", admin)
    result_command = command("close-first-match")
    if result["status"] != "COMPLETED":
        request(f"{match_path}/start-v2", admin, commandId=command("open-first-match"), expectedVersion=2)
        request(f"{match_path}/fair-play-attestation", admin, commandId=command("first-match-fair-play"),
                expectedVersion=3, homeFairPlay=0, awayFairPlay=-1)
        record_result(match_path, admin, result_command, homeScore=2, awayScore=1,
                      team1Players=[player_by_entry[first_match["homeEntryId"]]],
                      team2Players=[player_by_entry[first_match["awayEntryId"]]])
    elif result["lastCommandId"] != result_command:
        raise SystemExit("The demo match was completed with a different command")
    request(f"/admin/tournaments/{event_id}/operations/extend", admin, commandId=command("extend-tournament"),
            expectedRevision=0, endDate=str(utc_day + timedelta(days=15)), reason="Gia hạn lịch giải mô phỏng")
    request(f"/admin/tournaments/{event_id}/image", admin, method="PUT", expectedVersion=0,
            imageUrl="http://localhost:5173/images/venue-football.png")
    print("Ranked match recorded and demo tournament extended.", flush=True)
    seed_batch(venue, football_id, admin)


if __name__ == "__main__":
    try:
        main()
    except (LocalConnectionInterrupted, ResultNeedsReconciliation) as interruption:
        raise SystemExit(str(interruption)) from None
