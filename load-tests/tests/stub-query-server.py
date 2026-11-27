#!/usr/bin/env python3
"""TEST FIXTURE ONLY: a loopback stub of POST /v1/query for load-tests/load-client.sh. Not an experiment endpoint.

It binds 127.0.0.1 only, on a free port, and writes that port to PORT_FILE. It stops by itself after LIFETIME
seconds. It answers every POST with a canned JSON body and never reads or logs the request body.

Usage: python3 -B -I load-tests/tests/stub-query-server.py PORT_FILE MODE FROM_K LIFETIME_S
  MODE      normal | abst400 | abst429 | abst429-object | dep503 | abst503 | validation | refusal | other-reason-400
  FROM_K    from the FROM_K-th request on (0-based, counted over all clients) the answer is the MODE's shape; the
            requests before it get the normal answer

The shapes are the ones the runtime produces (read from the code, not recorded from the deployed API):
  abst400 / abst429 / abst503  HTTP 200, answer abstained, abstention MODEL_FAILURE, message "model call failed
      (status N) (stage synthesis)" (Llm.scala:65, Types.scala:89-104). 400 is the provider's credit-balance-too-low
      and usage-limit answer; 429 is enforced_spend_limit_reached or ramp_limit_exceeded; 503 is a server error.
      The abstention is a one-element array (the Option as JSON); abst429-object is the same as a bare object.
  dep503      HTTP 503, error DEPENDENCY_UNAVAILABLE "the llm dependency is unavailable" (the circuit breaker).
  validation  MODEL_FAILURE with no status: "The model's answer could not be validated after 3 attempt(s)."
  refusal     a refusal-shaped abstention: MODEL_FAILURE with the message "reply: refusal" and no status
              (a provider refusal is HTTP 200 stop_reason refusal, not a provider status).
  other-reason-400  an abstention whose reason is not MODEL_FAILURE but whose message contains "(status 400)".
"""
import json
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

port_file, mode, from_k, life = sys.argv[1], sys.argv[2], int(sys.argv[3]), int(sys.argv[4])
lock = threading.Lock()
count = [0]

OK = {"state": "completed", "answer": {"answerStatus": "supported", "claims": [{"x": 1}], "abstention": []}}


def abst(reason, message, as_array=True):
    a = {"reason": reason, "message": message}
    return {"state": "completed", "answer": {"answerStatus": "abstained", "claims": [], "abstention": [a] if as_array else a}}


def failure(m):
    """Returns (http_code, body) for the failure shape of mode m."""
    if m == "abst400":
        return 200, abst("MODEL_FAILURE", "model call failed (status 400) (stage synthesis)")
    if m == "abst429":
        return 200, abst("MODEL_FAILURE", "model call failed (status 429) (stage synthesis)")
    if m == "abst429-object":
        return 200, abst("MODEL_FAILURE", "model call failed (status 429) (stage planner)", as_array=False)
    if m == "abst503":
        return 200, abst("MODEL_FAILURE", "model call failed (status 503) (stage synthesis)")
    if m == "dep503":
        return 503, {"error": {"code": "DEPENDENCY_UNAVAILABLE", "message": "the llm dependency is unavailable",
                               "retryable": True, "requestId": "r", "traceId": "t"}}
    if m == "validation":
        return 200, abst("MODEL_FAILURE", "The model's answer could not be validated after 3 attempt(s). (stage synthesis)")
    if m == "refusal":
        return 200, abst("MODEL_FAILURE", "reply: refusal")
    if m == "other-reason-400":
        return 200, abst("INSUFFICIENT_EVIDENCE", "model call failed (status 400) (stage synthesis)")
    return 200, OK


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_POST(self):
        n = int(self.headers.get("Content-Length", "0"))
        self.rfile.read(n)
        with lock:
            k = count[0]
            count[0] += 1
        code, body = (200, OK) if k < from_k or mode == "normal" else failure(mode)
        data = json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


srv = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
with open(port_file, "w") as f:
    f.write(str(srv.server_address[1]) + "\n")
threading.Thread(target=srv.serve_forever, daemon=True).start()
time.sleep(life)
srv.shutdown()
