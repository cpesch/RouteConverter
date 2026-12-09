"""Rolling ledger state for the nightly failure-triage pipeline.

The ledger carries what the triage must remember between nights: flaky
occurrences per signature, the consecutive infra-failure streak per workflow
and the environment drift seen between nights. It used to live in the bodies
of three ``from:nightly`` ledger issues; it now travels as the
``nightly-ledger`` workflow artifact (``nightly-ledger.json``), which the
maintainer cockpit (rc-meta spec 00084) reads to show it on the Agenda.

Pure functions, no network access. Python 3 stdlib only.
"""

import json
from datetime import date

import nightly_decide
import nightly_issue

ARTIFACT_NAME = "nightly-ledger"
FILE_NAME = "nightly-ledger.json"
VERSION = 1
FLAKY_KEEP_DAYS = 30
DRIFT_KEEP = 20


def empty():
    return {
        "version": VERSION,
        "repo": "",
        "updated": "",
        "run_url": "",
        "flaky": {},
        "infra": {"streaks": {}},
        "drift": [],
    }


def _flaky_entry(value):
    """One ``flaky`` entry: ``{"test", "workflow", "dates"}``; a bare date list is the legacy form."""
    if isinstance(value, list):
        return {"test": "", "workflow": "build", "dates": [d for d in value if isinstance(d, str)]}
    if isinstance(value, dict) and isinstance(value.get("dates"), list):
        return {
            "test": value.get("test") if isinstance(value.get("test"), str) else "",
            "workflow": value.get("workflow") if isinstance(value.get("workflow"), str) else "build",
            "dates": [d for d in value["dates"] if isinstance(d, str)],
        }
    return None


def parse(text):
    """Parse ``nightly-ledger.json``; anything malformed yields :func:`empty`."""
    try:
        data = json.loads(text)
    except (TypeError, ValueError):
        return empty()
    if not isinstance(data, dict):
        return empty()
    ledger = empty()
    flaky = data.get("flaky")
    if isinstance(flaky, dict):
        for sig, value in flaky.items():
            entry = _flaky_entry(value)
            if entry is not None:
                ledger["flaky"][str(sig)] = entry
    infra = data.get("infra")
    if isinstance(infra, dict):
        ledger["infra"]["streaks"] = nightly_decide.infra_streaks(infra)
    drift = data.get("drift")
    if isinstance(drift, list):
        ledger["drift"] = [entry for entry in drift if isinstance(entry, dict)]
    for key in ("repo", "updated", "run_url"):
        if isinstance(data.get(key), str):
            ledger[key] = data[key]
    return ledger


def from_issues(open_issues):
    """Seed a ledger from the legacy ledger issues (one-time migration).

    Returns ``(ledger, numbers)``: the state found in the open ``nightly:
    flaky ledger`` / ``nightly: infra streak`` issue bodies, and the numbers
    of every open legacy ledger issue (drift log included) so the caller can
    close them.
    """
    ledger = empty()
    titles = {title: kind for kind, title in nightly_issue.LEDGER_TITLES.items()}
    numbers = []
    for issue in open_issues:
        kind = titles.get(issue.get("title"))
        if kind is None:
            continue
        numbers.append(issue["number"])
        state = nightly_issue.parse_state(issue.get("body") or "") or {}
        if kind == "flaky":
            for sig, dates in state.items():
                entry = _flaky_entry(dates)
                if entry is not None:
                    ledger["flaky"][sig] = entry
        elif kind == "infra":
            ledger["infra"]["streaks"] = nightly_decide.infra_streaks(state)
    return ledger, sorted(numbers)


def flaky_dates(ledger):
    """``{signature: [dates]}``, the view nightly_decide counts flaky occurrences on."""
    return {sig: list(entry["dates"]) for sig, entry in ledger["flaky"].items()}


def record_flaky(ledger, signature, date_iso, test="", workflow="build"):
    entry = ledger["flaky"].setdefault(signature, {"test": "", "workflow": workflow, "dates": []})
    if test:
        entry["test"] = test
    entry["workflow"] = workflow
    if date_iso not in entry["dates"]:
        entry["dates"].append(date_iso)


def set_infra(ledger, workflow, streak):
    ledger["infra"]["streaks"][workflow] = streak


def add_drift(ledger, date_iso, workflow, run_url, diff):
    if not diff:
        return
    ledger["drift"].append({"date": date_iso, "workflow": workflow, "run_url": run_url, "diff": diff})


def finish(ledger, repo, today, updated, run_url):
    """Prune old entries and stamp the ledger before it is written."""
    flaky = {}
    for sig, entry in ledger["flaky"].items():
        kept = sorted(d for d in entry["dates"] if (today - date.fromisoformat(d)).days < FLAKY_KEEP_DAYS)
        if kept:
            flaky[sig] = {**entry, "dates": kept}
    ledger["flaky"] = flaky
    ledger["drift"] = ledger["drift"][-DRIFT_KEEP:]
    ledger["repo"] = repo
    ledger["updated"] = updated
    ledger["run_url"] = run_url
    return ledger


def dump(ledger):
    return json.dumps(ledger, indent=2, sort_keys=True) + "\n"
