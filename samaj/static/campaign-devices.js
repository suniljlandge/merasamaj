(() => {
  "use strict";
  const endpoint = "/api/admin/campaign-devices";
  const list = document.querySelector("#devices-list");
  const template = document.querySelector("#device-row");
  const status = document.querySelector("#devices-status");
  const filter = document.querySelector("#devices-filter");
  const search = document.querySelector("#devices-search");
  const refresh = document.querySelector("#devices-refresh");
  let devices = [];

  function render() {
    list.replaceChildren();
    const term = search.value.trim().toLowerCase();
    for (const item of devices) {
      if (item.status !== filter.value) continue;
      const { name, mobileMasked, cityName, deviceName, memberType, code } = item;
      if (![name, mobileMasked, cityName].some(value => String(value || "").toLowerCase().includes(term))) continue;

      const row = template.content.firstElementChild.cloneNode(true);
      row.querySelector("[data-member]").textContent = name;
      const type = memberType === "family" ? "Family member" : "Member";
      row.querySelector("[data-details]").textContent = [type, mobileMasked, cityName].join(" · ");
      row.querySelector("[data-device]").textContent = deviceName;
      const date = new Date(item.requestedAt);
      if (!Number.isNaN(date.getTime())) row.querySelector("[data-date]").textContent = "Requested " + date.toLocaleString();

      const pending = item.status === "pending";
      const approve = row.querySelector("[data-approve]");
      const deny = row.querySelector("[data-deny]");
      if (pending) {
        row.querySelector("[data-code]").textContent = code ? "Code " + code : "Code unavailable";
        approve.disabled = !code;
        approve.onclick = () => decide(item, "approve");
      } else {
        row.querySelector("[data-code]").remove();
        approve.remove();
      }
      deny.textContent = pending ? "Reject" : "Revoke";
      deny.onclick = () => decide(item, pending ? "reject" : "revoke");
      list.append(row);
    }
    if (!list.childElementCount) {
      list.textContent = term ? "No matching devices." :
        filter.value === "pending" ? "No requests awaiting approval." : "No approved phones.";
    }
  }

  async function request(path, options) {
    const response = await fetch(path, { cache: "no-store", ...options });
    if (!response.headers.get("content-type")?.includes("application/json")) {
      throw new Error("Could not load device approvals. Refresh the page and sign in again.");
    }
    const data = await response.json();
    if (!response.ok) throw new Error(data.error || "Device request failed. Refresh and try again.");
    return data;
  }

  async function decide(item, action) {
    const identity = [item.name, item.mobileMasked, item.cityName, item.deviceName].join(" · ");
    const prompts = {
      approve: "Have you verified this member and matched code " + item.code +
        " on their phone? Approving replaces the previous phone and ends the current session.",
      reject: "Reject this request? The currently approved phone will keep its access.",
      revoke: "Revoke this phone and end its session? The member will need approval to sign in again.",
    };
    if (!window.confirm(identity + "\n\n" + prompts[action])) return;
    await update(endpoint + "/" + encodeURIComponent(item.requestId) + "/" + action);
  }

  async function update(actionPath) {
    refresh.disabled = filter.disabled = search.disabled = true;
    list.replaceChildren();
    status.textContent = actionPath ? "Updating device…" : "Loading devices…";
    try {
      if (actionPath) {
        await request(actionPath, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: "{}",
        });
      }
      const data = await request(endpoint);
      devices = data.items;
      for (const option of filter.options) {
        const count = devices.filter(item => item.status === option.value).length;
        option.textContent = (option.value === "pending" ? "Pending" : "Approved") + " (" + count + ")";
      }
      render();
      status.textContent = actionPath ? "Device updated." : "";
      filter.disabled = search.disabled = false;
    } catch (error) {
      status.textContent = error.message;
    } finally {
      refresh.disabled = false;
    }
  }

  refresh.onclick = () => update();
  filter.onchange = search.oninput = render;
  update();
})();
