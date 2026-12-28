# Family Tree Loading Investigation

**Status:** Complete  
**Date:** Investigation of "Loading family tree..." infinite state  

---

## Summary Answer

The family tree page is stuck at "Loading family tree..." because the entire `<script type="module">` block in `samaj/templates/family-tree.html` **silently fails to execute** when the CDN imports cannot be fetched. The script's first three lines are ES module `import` statements pointing at external CDN URLs (`esm.sh` and `unpkg.com`). In a standard ES module, `import` declarations are hoisted and resolved before the module body runs — so if any import fails (network unreachable, CDN down, or offline environment), the entire module script is aborted. None of the error listeners, none of the helper functions, and not even the `loadTree()` call at the bottom ever execute. The HTML's static "Loading family tree..." div remains unchanged forever.

A secondary (latent) cause: even when the CDN is reachable, the backend API can return HTTP 500 if `tenant_query` raises an unhandled `TenantError` inside the route handler, which the JS would catch and display as an error message rather than infinite loading. However, this would not produce the described symptom.

---

## Evidence

### 1. Family tree component and data fetching

**File:** `samaj/templates/family-tree.html`

The page is a Jinja2 template served by Flask. The entire rendering logic lives in a single inline `<script type="module">` block (lines 269–1484). The script:

- Extracts `memberId` from `window.location.pathname.split("/").pop()` — correct for URLs like `/family-tree/<id>`.
- Fetches `/api/family-tree/${memberId}` via `loadTree()`.
- On success, clears `#family-tree-flow` and mounts a ReactFlow canvas.
- On failure, calls `renderError(message)` which replaces the loading div content.

The initial HTML has two "Loading family tree…" strings:
- `<h1 id="family-tree-title">Loading family tree...</h1>` (hero section)
- `<div class="tree-loading">Loading family tree...</div>` inside `#family-tree-flow`

The JS clears both on success. Neither is cleared if the script never runs.

### 2. CDN imports — the root cause

**File:** `samaj/templates/family-tree.html`, lines 270–282

```js
import React from "https://esm.sh/react@18.3.1?dev";
import { createRoot } from "https://esm.sh/react-dom@18.3.1/client?dev";
import {
  Background, Controls, Handle, MiniMap, Panel, Position,
  ReactFlow, ReactFlowProvider, useReactFlow,
} from "https://esm.sh/@xyflow/react@12.10.2?dev&bundle&deps=react@18.3.1,react-dom@18.3.1";
```

Also uses a stylesheet from a second CDN:
```html
<link rel="stylesheet" href="https://unpkg.com/@xyflow/react@12.10.2/dist/style.css">
```

**None of these libraries are bundled locally.** There are no copies of React, `react-dom`, or `@xyflow/react` in `samaj/static/`. The page is entirely dependent on two external CDNs being reachable from the user's browser at page-load time.

**ES module semantics:** The browser evaluates `import` declarations before running the module body. If the network request for any of the three CDN modules fails (CORS error, network timeout, CDN outage, offline environment), the entire module script is aborted with a network error. The error listeners registered later in the script body (`window.addEventListener("error", ...)`, `window.addEventListener("unhandledrejection", ...)`) are never registered because the script body never ran. No error message is shown; the loading div stays unchanged.

**No local fallback or bundling exists.** The older reference files `family-tree-module-check.mjs` and `output_family_tree_module.js` at the repo root use the same CDN pattern — this is confirmed as the intended approach, not an oversight in one file.

### 3. API endpoint — exists and is correct

**File:** `samaj/app.py`, lines 3631–3680

```python
@app.get("/api/family-tree/<id>")
def get_family_tree(id):
    document_id = object_id_or_none(id)
    if not document_id:
        return jsonify({"error": "Not found"}), 404
    if not can_access_directory():
        return jsonify({"error": "Forbidden"}), 403
    document = get_collection().find_one(tenant_query({"_id": document_id}))
    if not document:
        return jsonify({"error": "Not found"}), 404
    if not can_view_family_tree(document):
        return jsonify({"error": "Forbidden"}), 403
    serialized = serialize_registration_document(document)
    return jsonify({
        "member": { ... },
        "graph": build_family_tree_graph_data(serialized),
    })
```

The route exists and returns the expected JSON shape (`{ member: {...}, graph: { nodes: [...], edges: [...] } }`). The JS in `family-tree.html` correctly reads `payload.graph.nodes` and `payload.graph.edges`.

### 4. Loading state management — no stuck flag

There is no boolean `isLoading` flag in the frontend code. The loading state is purely structural: the "Loading family tree..." text in the HTML is the initial static content that gets replaced. The replacement happens in `loadTree()`:

```js
flowElement.innerHTML = "";           // clears the loading div
const root = createRoot(flowElement); // mounts React
root.render(React.createElement(FlowApp, { nodes, edges }));
```

The `titleElement.textContent` is also updated. These only execute if `loadTree()` runs and the fetch succeeds. If the module script never executes, neither happens.

### 5. Backend issues that could prevent data from arriving

**Unhandled `TenantError` in `tenant_query`** (`samaj/app.py`, lines 3645, 5774–5783):

```python
def tenant_query(query=None):
    try:
        return scoped_query(current_tenant_scope(), query)
    except TenantError:
        # Only bypasses in testing mode for public sessions without cityId
        if current_app.testing and is_public_session() and ...:
            return dict(query or {})
        raise   # <-- re-raises in production
```

If `current_tenant_scope()` raises `TenantError` (e.g., the city is inactive, or the user's city does not match their session), the exception propagates out of `get_family_tree` with no handler at the route level, causing Flask to return HTTP 500. This would cause the JS `catch` block to call `renderError("Unable to load family tree.")` — displaying an error message, **not** infinite loading. So this is not the described symptom but is a latent backend bug.

**`birthYear` missing for family members** (`samaj/app.py`, lines 6155–6225):

The applicant node gets both `birthDate` and `birthYear` fields. Family member nodes get `birthDate` but not `birthYear`. The `InfoBadge` component in `family-tree.html` accepts both props and handles the absence gracefully (falls back to empty). This is a cosmetic gap but does not affect loading.

### 6. Auth/permission chain — correct

The page route (`/family-tree/<id>`) checks `can_access_directory()` and `can_view_family_tree(document)` and renders the template. Both checks happen server-side before the page is served. If the user lacks permission, they are redirected to `/directory`, not shown the loading page. So infinite loading is not caused by auth.

The API route uses the same two checks. `can_view_family_tree` returns `True` for campaigner sessions and delegates to `role_can("access_family_tree")` for staff. The default role config at line 8100–8188 grants `access_family_tree: True` for `admin`, `operator`, `viewer`, `super_admin`, and `False` for `campaigner` (but `is_campaigner_session()` short-circuits this — campaigners still have access via line 5950).

---

## Conclusions

### Root cause: CDN-dependent ES module imports

The `<script type="module">` in `family-tree.html` unconditionally imports React and `@xyflow/react` from `esm.sh` CDN. When these CDN URLs are unreachable (slow network, CDN outage, corporate proxy, offline environment), the browser aborts the module before executing any of the script body. The loading placeholder is never replaced, and no error is displayed to the user — producing the exact "stuck at Loading family tree..." symptom described.

### Secondary latent issue: unhandled `TenantError` in API route

The `get_family_tree` API calls `tenant_query()` which can raise `TenantError` in production. This propagates as a 500 response. The JS catches it and shows an error message (not infinite loading), but it means the tree may fail for users with misconfigured city assignments.

---

## Recommendations

### Fix 1 (addresses root cause): Bundle or self-host the dependencies

Replace the CDN imports with locally bundled files. Use a build step (esbuild, Vite, or Rollup) to bundle React and `@xyflow/react` into a file served from `samaj/static/`.

```js
// Replace CDN imports with local bundles in samaj/static/
import React from "/static/vendor/react.js";
import { createRoot } from "/static/vendor/react-dom-client.js";
import { ReactFlow, ReactFlowProvider, ... } from "/static/vendor/xyflow.js";
```

This eliminates the external CDN dependency entirely and makes the feature work offline or in restricted networks.

### Fix 2 (addresses root cause, lower effort): Add `import` error handling

If bundling is not immediately feasible, add a top-level error boundary around the module imports using a dynamic `import()` inside a try/catch, combined with a fallback message shown before the imports are attempted:

```html
<script>
  // Runs synchronously before the module script, sets a fallback.
  window.__treeLoadTimeout = setTimeout(() => {
    const el = document.querySelector("#family-tree-flow");
    if (el && el.querySelector(".tree-loading")) {
      el.innerHTML = '<div class="tree-error">Could not load tree renderer (network error). Please check your connection and reload.</div>';
    }
  }, 10000);
</script>
<script type="module">
  clearTimeout(window.__treeLoadTimeout);
  // ... existing code
</script>
```

This catches the CDN timeout case and informs the user instead of leaving them in infinite loading.

### Fix 3 (addresses secondary issue): Handle `TenantError` in `get_family_tree`

Wrap the `tenant_query` call in the API route with explicit error handling:

```python
try:
    document = get_collection().find_one(tenant_query({"_id": document_id}))
except TenantError:
    return jsonify({"error": "Forbidden"}), 403
```

This converts tenant scope errors from HTTP 500 to a clean 403, which the JS already handles gracefully.

### Fix 4 (minor): Add `birthYear` to family member nodes

In `build_family_tree_graph_data`, family member nodes are missing `birthYear`. Add:

```python
"birthYear": clean_text(member.get("birthYear") or ""),
```

alongside the existing `"birthDate"` field (line ~6221 in `samaj/app.py`). The `InfoBadge` component in `family-tree.html` uses `birthYear` as a fallback when `birthDate` is absent.
