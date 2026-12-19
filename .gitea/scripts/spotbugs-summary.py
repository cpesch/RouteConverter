#!/usr/bin/env python3
"""Summarize every module's target/spotbugsXml.xml into one report.

Invoked from .gitea/workflows/verify.yml's spotbugs step after
`mvn test-compile spotbugs:spotbugs` has run, from the repository root.
A file rather than an inline heredoc so it can be run and tested on its own.

Same threshold + exclude filter as the pom's spotbugs-check execution,
just applied to spotbugs:spotbugs output (see the step's comment for why
spotbugs:spotbugs instead of spotbugs:check).
"""

import glob
import sys
import xml.etree.ElementTree as ET

PRIORITY = {"1": "High", "2": "Medium", "3": "Low"}

reports = sorted(glob.glob("**/target/spotbugsXml.xml", recursive=True))
if not reports:
    # No reports means no analysis ran (wrong CWD, a module not
    # binding the goal, a plugin quirk) — that is not a pass.
    msg = "no spotbugsXml.xml reports found; SpotBugs did not run"
    with open("/tmp/verify-spotbugs-summary.txt", "w") as out:
        out.write(msg + "\n")
    print(f"::error::SpotBugs: {msg}")
    sys.exit(1)

bugs, errors = [], []
for path in reports:
    module = path.rsplit("/target/spotbugsXml.xml", 1)[0] or "."
    root = ET.parse(path).getroot()
    for bug in root.iter("BugInstance"):
        where = ""
        line = bug.find("SourceLine")
        if line is None:
            line = bug.find("Method/SourceLine")
        if line is None:
            line = bug.find("Class/SourceLine")
        if line is not None:
            start = line.get("start")
            where = f" At {line.get('sourcefile')}" + (f":[line {start}]" if start else "")
        cls = bug.find("Class")
        name = f" [{cls.get('classname')}]" if cls is not None else ""
        bugs.append(f"{module}: {PRIORITY.get(bug.get('priority'), bug.get('priority'))}: "
                    f"{bug.findtext('LongMessage', '').strip()}{name}{where} {bug.get('type')}")
    summary = root.find("Errors")
    # check fails on errors; missing classes alone do not count
    if summary is not None and int(summary.get("errors", 0)):
        errors.append(f"{module}: {summary.get('errors')} analysis errors, "
                      f"{summary.get('missingClasses')} missing classes")

with open("/tmp/verify-spotbugs-summary.txt", "w") as out:
    for entry in bugs + errors:
        out.write(entry + "\n")
    out.write(f"Total bugs: {len(bugs)}, modules with analysis errors: {len(errors)}\n")
print(open("/tmp/verify-spotbugs-summary.txt").read(), end="")

if bugs or errors:
    # "<bugs> <modules with errors>": the report step words its headline
    # by which of the two is non-zero
    with open("/tmp/verify-spotbugs-failed", "w") as marker:
        marker.write(f"{len(bugs)} {len(errors)}\n")
    print(f"::error::SpotBugs: {len(bugs)} bugs, {len(errors)} modules with analysis errors")
    sys.exit(1)
