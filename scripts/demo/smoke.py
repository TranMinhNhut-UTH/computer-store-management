"""Opt-in HTTP acceptance on the verified isolated demo. Creates demo documents, never development data."""
import datetime
import http.cookiejar
import json
import secrets
import urllib.error
import urllib.request
import demo


class Session:
    def __init__(self, base, username, password):
        self.base = base
        self.http = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.request("POST", "/api/v1/auth/login", {"username": username, "password": password})

    def request(self, method, path, body=None, status=200, headers=None):
        headers = dict(headers or {})
        if method != "GET":
            csrf = self.request("GET", "/api/v1/auth/csrf")
            headers[csrf["headerName"]] = csrf["token"]
        data = json.dumps(body).encode() if body is not None else None
        if data is not None:
            headers["Content-Type"] = "application/json"
        try:
            response = self.http.open(urllib.request.Request(self.base + path, data=data, headers=headers, method=method), timeout=15)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            demo.check(response.code == status, f"{method} {path}: expected {status}, actual {response.code}")
            text = response.read()
            return json.loads(text) if text else None


def run():
    demo.prepare_state()
    ready = json.loads(demo.READY.read_text())
    base = ready["health"].removesuffix("/api/health")
    demo.check(base.startswith("http://127.0.0.1:"), "Only the local demo is accepted")
    pipe = json.loads(demo.CONFIG.read_text())["pipe"]
    mysql = demo.Path(demo.os.environ.get("CSM_MYSQL_HOME", demo.DEFAULT_MYSQL)) / "bin/mysql.exe"
    command = [str(mysql), "--no-defaults", "--protocol=PIPE", f"--socket={pipe}", "--user=root"]
    demo.check(demo.mysql_identity(command, pipe), "Verify the isolated demo before any HTTP writes")
    password = demo.demo_password()
    roles = {name: Session(base, name + ".demo", password) for name in ("manager", "sales", "warehouse", "admin")}
    del password
    manager, sales, warehouse, admin = (roles[name] for name in ("manager", "sales", "warehouse", "admin"))
    checks = []
    for name, session in roles.items():
        session.request("GET", "/api/v1/auth/me")
        session.request("GET", "/api/v1/auth/ui-capabilities")
        checks.append(name + ": identity/capabilities PASS")
    admin.request("GET", "/api/v1/employees")
    manager.request("GET", "/api/v1/employees", status=403)
    for path in ("categories", "products", "suppliers", "customers"):
        manager.request("GET", "/api/v1/" + path)
    admin.request("GET", "/api/v1/sales-orders", status=403)
    warehouse.request("GET", "/api/v1/sales-orders", status=403)
    stock_path = "/api/v1/reports/inventory/products/1"
    initial = int(manager.request("GET", stock_path)["quantityOnHand"])
    suffix = secrets.token_hex(4)
    purchase = warehouse.request("POST", "/api/v1/purchases", {"supplierId": "1", "notes": "Demo smoke " + suffix}, status=201)
    purchase_path = "/api/v1/purchases/" + purchase["id"]
    warehouse.request("POST", purchase_path + "/items", {"productId": "1", "quantity": "2", "unitCost": "500"})
    warehouse.request("POST", purchase_path + "/confirm")
    order = sales.request("POST", "/api/v1/sales-orders", {"notes": "Integrated demo " + suffix}, status=201)
    path = "/api/v1/sales-orders/" + order["id"]
    sales.request("POST", path + "/items", {"productId": "1", "quantity": "2"})
    confirmed = sales.request("POST", path + "/confirm")
    amount = int(confirmed["totalAmount"])
    key = str(demo.uuid.uuid4())
    sales.request("POST", path + "/payments", {"amount": str(amount // 4), "method": "CASH"}, status=201, headers={"Idempotency-Key": key})
    sales.request("POST", path + "/payments", {"amount": str(amount // 4), "method": "CASH"}, headers={"Idempotency-Key": key})
    manager.request("POST", path + "/complete")
    manager.request("POST", path + "/payments", {"amount": str(amount - amount // 4), "method": "CARD"}, status=201,
                    headers={"Idempotency-Key": str(demo.uuid.uuid4())})
    returned = sales.request("POST", path + "/returns", {"reason": "No restock demo " + suffix}, status=201)
    return_path = path + "/returns/" + returned["id"]
    sales.request("POST", return_path + "/items", {"salesOrderItemId": confirmed["items"][0]["id"], "quantity": "1", "restockQuantity": "0"})
    sales.request("POST", return_path + "/confirm", status=403)
    manager.request("POST", return_path + "/confirm")
    balance = manager.request("GET", path + "/payments")
    demo.check(balance["paidAmount"] == str(amount // 2) and balance["outstandingAmount"] == "0", "Payment/refund read-back mismatch")
    demo.check(int(manager.request("GET", stock_path)["quantityOnHand"]) == initial, "Purchase/Sale/no-restock balance mismatch")
    stocktake = warehouse.request("POST", "/api/v1/stocktakes", {"stocktakeNo": "DEMO-SMOKE-" + suffix, "productIds": ["1"]}, status=201)
    counted = warehouse.request("POST", "/api/v1/stocktakes/" + stocktake["id"] + "/items/1/count", {"countedQuantity": str(initial + 1)})
    demo.check(counted["status"] == "PENDING_APPROVAL", "Variance lifecycle mismatch")
    adjustment = warehouse.request("POST", "/api/v1/adjustments/from-stocktakes/" + stocktake["id"],
                                   {"adjustmentNo": "DEMO-ADJ-" + suffix, "reason": "Integrated count correction"}, status=201)
    manager.request("POST", "/api/v1/adjustments/" + adjustment["id"] + "/approve")
    demo.check(int(manager.request("GET", stock_path)["quantityOnHand"]) == initial + 1, "Adjustment read-back mismatch")
    manager.request("GET", "/api/v1/inventory/movements")
    manager.request("GET", "/api/v1/reports/inventory?filter=ALL")
    today = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=7))).date().isoformat()
    report = manager.request("GET", f"/api/v1/reports/revenue?fromDate={today}&toDate={today}")
    result = {"checks": checks + ["Staff/Catalog/Partners/Purchasing/Sales/Payment/Return/Stocktake/Adjustment/Ledger/Reports PASS"],
              "orderId": order["id"], "returnId": returned["id"], "purchaseId": purchase["id"],
              "stocktakeId": stocktake["id"], "adjustmentId": adjustment["id"], "paymentNet": balance["paidAmount"],
              "expectedStock": str(initial + 1), "actualStock": manager.request("GET", stock_path)["quantityOnHand"],
              "reportSummary": report["summary"], "frontend": ready["frontend"]}
    (demo.STATE / "smoke-evidence.json").write_text(json.dumps(result, indent=2), encoding="utf-8")
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    try:
        run()
    except (OSError, RuntimeError, ValueError) as error:
        raise SystemExit("Demo smoke stopped: " + str(error))
