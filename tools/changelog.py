"""Render the GitHub release body from the same entries bundled into the app."""
import argparse
import datetime
import json
import pathlib
import re

ROOT = pathlib.Path(__file__).resolve().parents[1]
SOURCE = ROOT / "app/src/main/assets/changelog.json"
BODY = ROOT / "docs/NEXT_RELEASE.md"
BADGES = {"New": "🟢", "Improve": "🟣", "Fix": "🟡"}
REPO = "https://github.com/emmandesu/CineJoy-Android"


def render():
    versions = json.loads(SOURCE.read_text(encoding="utf-8"))
    gradle = (ROOT / "app/build.gradle").read_text(encoding="utf-8")
    code = int(re.search(r"versionCode\s+(\d+)", gradle)[1])
    version = re.search(r"versionName\s+'([^']+)'", gradle)[1]
    current = versions[0]
    preview = current.get("preview", False)
    public = versions[1:] if preview else versions
    if len(versions) < 2 or any("preview" in v for v in public):
        raise ValueError("Only the newest entry may be a preview. Keep the previous release for comparison.")
    if (public[0]["version"], public[0]["build"]) != (version, code):
        raise ValueError("Match the newest version and build to app/build.gradle")
    previous = None
    for index, item in enumerate(versions):
        if datetime.date.fromisoformat(item["date"]).isoformat() != item["date"]:
            raise ValueError("Use YYYY-MM-DD dates")
        if not (index == 0 and preview):
            if not re.fullmatch(r"\d+\.\d+\.\d+", item["version"]):
                raise ValueError("Invalid version")
            if previous is not None and item["build"] >= previous:
                raise ValueError("List releases newest first")
            previous = item["build"]
        if not item["changes"]:
            raise ValueError("Empty changelog")
        for change in item["changes"]:
            if (not isinstance(change, list) or len(change) not in (2, 3)
                    or not all(isinstance(text, str) and text.strip() for text in change)
                    or change[0] not in BADGES):
                raise ValueError(f"Invalid change {change!r}")
    day = datetime.date.fromisoformat(current["date"])
    label = "In testing" if preview else f"Version v{version} ({code})"
    lines = ["## Changelog", "", f"**{label}** · {day.day} {day:%B %Y}", ""]
    for kind, title, *details in current["changes"]:
        line = f"- {BADGES[kind]} **{kind}** {title}"
        if details:
            line += "<br>\n  " + details[0]
        lines.append(line)
    base = "v" + versions[1]["version"]
    target = "main" if preview else "v" + version
    comparison = base + "..." + target
    lines += ["", f"[Full list of changes · {comparison}]({REPO}/compare/{comparison})", ""]
    return "\n".join(lines)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    body = render()
    if args.check:
        if BODY.read_text(encoding="utf-8") != body:
            raise SystemExit("Refresh docs/NEXT_RELEASE.md with python3 tools/changelog.py")
    else:
        BODY.write_text(body, encoding="utf-8")
