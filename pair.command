#!/bin/zsh
set -eu
umask 077
# The CLI mints a single-use credential. It never appears in argv, stdout or a log.
python3 - "$@" <<'PY'
from pathlib import Path
import subprocess, re, json, os, tempfile, http.client, sys
home=Path.home()
folder=home/'Library/Application Support/T3Craft/config'
folder.mkdir(mode=0o700,parents=True,exist_ok=True)
scopes=["orchestration:read","orchestration:operate","diagnostics:read"]
if sys.argv[1:]==["--tools"]:
    scopes+=["filesystem:read","terminal:read","terminal:operate","preview:operate","source-control:write"]
elif sys.argv[1:]:
    raise SystemExit("Use pair.command or pair-tools.command.")
try:
    connection=http.client.HTTPConnection("127.0.0.1",3773,timeout=8)
    connection.request("GET","/.well-known/t3/environment")
    if json.load(connection.getresponse()).get("orchestrationProtocolVersion")!=2:
        raise ValueError()
    token=subprocess.check_output([str(home/".t3/bin/t3"),"pair","--label","Blockshell",
        *[arg for scope in scopes for arg in ("--scope",scope)]],
        text=True,stderr=subprocess.STDOUT,timeout=15)
    credential=re.search(r"Token: (\S+)",token)[1]
    connection.request("POST","/api/auth/browser-session",json.dumps({"credential":credential}),
                       {"Content-Type":"application/json","User-Agent":"Blockshell/0.8.2"})
    response=connection.getresponse()
    cookie=response.getheader("set-cookie").split(";")[0]
    state=json.load(response)
    if response.status!=200 or not state["authenticated"] or set(state.get("permissions",state["scopes"]))!=set(scopes) or not re.fullmatch(r"t3_session_3773(?:_[a-f0-9]+)?=[A-Za-z0-9._~%+/=-]{12,4096}",cookie):
        raise ValueError()
    with tempfile.NamedTemporaryFile("w",dir=folder,delete=False) as temp:
        temp.write(cookie)
    os.replace(temp.name,folder/"t3craft.session")
    print("Blockshell connected. In Terminal, use More > Reconnect to T3 Code.")
except Exception:
    raise SystemExit("Pairing failed. Start T3 Code locally on port 3773 and check the version.")
PY
