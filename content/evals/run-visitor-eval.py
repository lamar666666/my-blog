"""Run through browser-harness, not plain Python. Only public read/navigation cases.

PowerShell: $env:BLOG_EVAL_ROOT=$PWD.Path; Get-Content -Raw content/evals/run-visitor-eval.py | browser-harness
This uses real configured models and may incur their normal request charges.
"""
import json
import os
import time
from pathlib import Path
from datetime import datetime, timezone

root = Path(os.environ["BLOG_EVAL_ROOT"])
origin = os.environ.get("BLOG_EVAL_ORIGIN", "https://www.lamarlog.cn").rstrip("/")
cases = json.loads((root / "content/evals/visitor-scenarios.json").read_text(encoding="utf-8"))
outcomes = []

def ax_nodes():
    return cdp("Accessibility.getFullAXTree")["nodes"]

def click_node(node):
    q = cdp("DOM.getBoxModel", backendNodeId=node["backendDOMNodeId"])["model"]["content"]
    click_at_xy(sum(q[0::2]) / 4, sum(q[1::2]) / 4)

def click_button(label):
    until = time.monotonic() + 8
    while time.monotonic() < until:
        matching = [n for n in ax_nodes() if n.get("role", {}).get("value") == "button"
                    and n.get("name", {}).get("value") == label]
        if matching:
            click_node(matching[0])
            return
        time.sleep(.2)
    raise AssertionError("missing button: " + label)

new_tab(origin)
wait_for_load()
cdp("Page.bringToFront")
for case in cases:
    started = time.monotonic()
    result = {"id": case["id"], "passed": False}
    try:
        goto_url(origin)
        wait_for_load()
        time.sleep(.4)
        click_button("\u6253\u5f00 AI \u52a9\u624b")
        js("window.__evalFetch=window.fetch;window.__evalLast=null;window.fetch=async(input,init)=>{const r=await window.__evalFetch(input,init);if(String(input).includes('/api/ai/graph/sessions/')&&r.ok&&r.headers.get('content-type')?.includes('application/json')){try{const s=await r.clone().json();if(s.runId)window.__evalLast={status:s.status,taskGoals:s.taskGoals||[],results:s.results||[],message:s.message}}catch{}}return r}")
        textbox = next(n for n in ax_nodes() if n.get("role", {}).get("value") == "textbox"
                       and n.get("name", {}).get("value", "").startswith("\u63d0\u95ee"))
        click_node(textbox)
        cdp("Input.insertText", text=case["goal"])
        click_button("\u53d1\u9001")
        last = None
        while time.monotonic() - started < 60:
            raw = js("JSON.stringify({state:window.__evalLast,url:location.pathname,disabled:document.querySelector('.ai-input textarea')?.disabled})")
            observation = json.loads(raw)
            last = observation.get("state")
            if last and last["status"] in ["COMPLETED", "FAILED", "CLARIFY", "STOPPED"] and not observation["disabled"]:
                break
            time.sleep(.4)
        if not last:
            raise AssertionError("no terminal graph response")
        result["status"] = last["status"]
        result["goals"] = last["taskGoals"]
        result["actions"] = [{"action": r["action"], "success": r["success"]} for r in last["results"]]
        result["finalPath"] = observation["url"]
        assert last["status"] == "COMPLETED", last.get("message", last["status"])
        assert len(last["taskGoals"]) >= case["expectedGoalCount"], "missing declared subgoals"
        assert all(g["status"] == "COMPLETED" for g in last["taskGoals"]), "unfinished goal"
        assert all(r["success"] for r in last["results"]), "failed browser receipt"
        final = case["expectedFinalPath"]
        assert observation["url"].startswith(final) if final.endswith("/") else observation["url"] == final
        if case.get("checkFirstCandidate"):
            search = next(r for r in last["results"] if r["action"]["type"] in ["search", "browse_articles"])
            candidates = search["observation"]["candidates"]
            assert candidates and observation["url"] == "/articles/" + candidates[0]["slug"], "wrong first result"
        if case.get("expectedPaths"):
            paths = [r["action"].get("path") for r in last["results"]]
            assert paths == case["expectedPaths"], "wrong page sequence"
        result["passed"] = True
    except Exception as error:
        result["error"] = str(error)[:500]
    finally:
        result["elapsedSeconds"] = round(time.monotonic() - started, 2)
        try:
            js("if(window.__evalFetch){window.fetch=window.__evalFetch;delete window.__evalFetch}")
            # Clear only this evaluation's conversation and any unfinished run.
            click_button("\u6e05\u7a7a\u5bf9\u8bdd")
        except Exception:
            pass
    outcomes.append(result)
    print(json.dumps({"id": result["id"], "passed": result["passed"], "elapsedSeconds": result["elapsedSeconds"]}), flush=True)

report = {"createdAt": datetime.now(timezone.utc).isoformat(), "scope": "three public visitor browser samples; not overall accuracy", "cases": outcomes}
output = root / ".runtime/assistant-eval/visitor-live-report.json"
output.parent.mkdir(parents=True, exist_ok=True)
output.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
assert all(r["passed"] for r in outcomes), "see .runtime/assistant-eval/visitor-live-report.json"
