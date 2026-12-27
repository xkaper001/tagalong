"""Moves a version from internal testing to production on Google Play. Used by .github/workflows/promote.yml.

    promote.py 1.1.0 20 [--dry-run]

Reads the service account from PLAY_SERVICE_ACCOUNT_JSON. A dry run lets Google check the change and then drops it.
"""
import base64, json, os, re, subprocess, sys, tempfile, time, urllib.error, urllib.parse, urllib.request

PACKAGE = "dev.xkaper.tagalong"
API = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{PACKAGE}/edits"


class Refused(Exception):
    pass


def version_code(version):
    """The same rule as in app/build.gradle.kts."""
    if not re.fullmatch(r"\d+\.\d{1,2}\.\d{1,2}", version):
        raise Refused(f"{version!r} does not look like 1.2.3")
    major, minor, patch = map(int, version.split("."))
    return major * 10_000 + minor * 100 + patch


def plan(tracks, code, percent):
    """The releases that production should have, worked out from all current tracks."""
    releases = {t["track"]: t.get("releases", []) for t in tracks}
    has = lambda r: str(code) in r.get("versionCodes", [])
    newest = lambda r: max(map(int, r.get("versionCodes", ["0"])))
    tested = [r for name in ("internal", "qa") for r in releases.get(name, []) if has(r) and r["status"] == "completed"]
    if not tested:
        raise Refused(f"{code} is not live on internal testing")
    production = [r for r in releases.get("production", []) if r["status"] != "draft"]
    if any(newest(r) > code for r in production):
        raise Refused("production already has a newer version")
    now = next((r for r in production if has(r)), None)
    if now and now["status"] == "completed":
        raise Refused(f"{code} is already out to everyone")
    if now and now.get("userFraction", 0) * 100 > percent:
        raise Refused(f"{code} already reaches more than {percent}% of users")
    release = {k: tested[0][k] for k in ("name", "versionCodes", "releaseNotes") if k in tested[0]}
    if percent == 100:
        return [{**release, "status": "completed"}]
    before = [r for r in production if r["status"] == "completed"]
    if not before:
        raise Refused("the first release to production has to go to 100%")
    return [{**release, "status": "inProgress", "userFraction": percent / 100}, *before]


def access_token(account):
    part = lambda data: base64.urlsafe_b64encode(data).rstrip(b"=")
    now = int(time.time())
    claims = {"iss": account["client_email"], "scope": "https://www.googleapis.com/auth/androidpublisher", "aud": account["token_uri"], "iat": now, "exp": now + 600}
    text = part(b'{"alg":"RS256","typ":"JWT"}') + b"." + part(json.dumps(claims).encode())
    with tempfile.NamedTemporaryFile("w") as key:
        key.write(account["private_key"])
        key.flush()
        signature = subprocess.run(["openssl", "dgst", "-sha256", "-sign", key.name], input=text, capture_output=True, check=True).stdout
    body = {"grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer", "assertion": (text + b"." + part(signature)).decode()}
    with urllib.request.urlopen(account["token_uri"], urllib.parse.urlencode(body).encode(), timeout=60) as answer:
        return json.load(answer)["access_token"]


def main(version, percent, dry_run):
    code = version_code(version)
    token = access_token(json.loads(os.environ["PLAY_SERVICE_ACCOUNT_JSON"]))

    def call(method, path="", body=None):
        data = None if body is None else json.dumps(body).encode()
        request = urllib.request.Request(API + path, data, {"Authorization": f"Bearer {token}", "Content-Type": "application/json"}, method=method)
        try:
            with urllib.request.urlopen(request, timeout=60) as answer:
                return json.loads(answer.read() or b"{}")
        except urllib.error.HTTPError as e:
            raise Refused(f"Google answered {e.code} to {method} {path.split('/')[-1]}: {e.read().decode(errors='replace')}")

    edit = "/" + call("POST", body={})["id"]
    committed = False
    try:
        releases = plan(call("GET", edit + "/tracks").get("tracks", []), code, percent)
        print(json.dumps(releases, indent=2))
        call("PUT", edit + "/tracks/production", {"track": "production", "releases": releases})
        call("POST", edit + ":validate")
        if dry_run:
            print("Google accepts this. Nothing was changed.")
        else:
            call("POST", edit + ":commit")
            committed = True
            print(f"{version} is on its way to {percent}% of users.")
    finally:
        if not committed:
            try:
                call("DELETE", edit)
            except Refused as e:
                print(f"Could not drop the unfinished change: {e}", file=sys.stderr)


if __name__ == "__main__":
    try:
        main(sys.argv[1], int(sys.argv[2]), "--dry-run" in sys.argv[3:])
    except Refused as e:
        print(f"::error::{str(e).replace(chr(10), ' ')}")
        sys.exit(1)
