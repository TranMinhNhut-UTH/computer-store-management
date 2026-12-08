# UAT Phase 1 - controlled operation

Use this guide only with an isolated UAT database. Do not run it against
`computer_store_dev` without a separate rollout approval. V1-V20 remain
unchanged. V21 checksum is `-1557248784`; it adds exactly four codes and four
MANAGER grants: `CATEGORY_REACTIVATE`, `PRODUCT_REACTIVATE`,
`SUPPLIER_REACTIVATE`, and `CUSTOMER_REACTIVATE`.

## 1. Preflight and V21 rollout

From the repository root, stop the backend, demo, Workbench clients, and all
other writers. Run the read-only preflight:

```powershell
.\scripts\operations\rollout-uat-phase1.ps1 -WritesStopped
```

The preflight verifies target `127.0.0.1:3306/computer_store_dev`, V1-V20
history, the 64-catalog/61-runtime-permission/85-grant manifest, a fresh backup,
and an isolated MySQL restore. Only after PASS, a valid backup, and explicit
operator approval, execute once:

```powershell
.\scripts\operations\rollout-uat-phase1.ps1 -Apply -WritesStopped
```

The script prompts for username/password without writing credentials. On any
failure, stop and inspect the report; never retry, repair, baseline, or restore
over the source automatically. Require V21 SUCCESS, checksum `-1557248784`,
exactly four new codes/four grants, and totals 61/85 before starting the app.

## 2. Start and seed UAT

Start the backend using [local-development-guide.md](local-development-guide.md)
with Hibernate `validate` and Flyway startup disabled. After a post-V21 backup,
run the seed dry-run and then apply only on the verified UAT target:

```powershell
.\scripts\seed\seed-uat.ps1
.\scripts\seed\seed-uat.ps1 -Apply -Prefix UATV1
```

The seed uses authenticated API and CSRF flows. It does not insert documents,
balances, payments, refunds, or ledger rows directly. Stop if a grant or target
guard fails; do not grant additional permissions.

## 3. Smoke checklist

- ADMIN: read Staff and Role/Permission; no unauthorized business actions.
- MANAGER: reactivate Category/Product/Supplier/Customer only when valid; check
  dashboard, Sales, Payment, Return, and Reports.
- SALES_STAFF: verify ownership-scoped workflows and data.
- WAREHOUSE_STAFF: verify only its approved Inventory/Purchasing/Adjustment flow.
- Verify 401/403, CSRF, empty/error states, and 1440px/375px layouts.

Do not mark browser smoke PASS when automation cannot connect; record the real
operator result before closing UAT.

## 4. Stop and safety

Stop frontend/backend with `Ctrl+C` in their terminals. Never enable automatic
Flyway on a database with existing history, edit V1-V20 history, grant ADMIN a
wildcard, or use UAT data as production evidence.
