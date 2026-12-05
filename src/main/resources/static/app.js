"use strict";

const ui = (id) => document.getElementById(id);
const statusNames = {
    NEW: "Новая",
    IN_PROGRESS: "В работе",
    RESOLVED: "Выполнена",
    CANCELLED: "Отменена"
};

const dateFormat = new Intl.DateTimeFormat("ru-RU", {
    day: "2-digit", month: "2-digit", year: "numeric", hour: "2-digit", minute: "2-digit"
});
const state = {
    page: 1,
    pageSize: 8,
    filters: new URLSearchParams(),
    listSequence: 0,
    detailSequence: 0,
    reportSequence: 0,
    catalog: null,
    details: null,
    edit: null
};

class ApiError extends Error {
    constructor(status, message) {
        super(message);
        this.status = status;
    }
}

async function api(path, method = "GET", data, allowUnauthorized = false) {
    const options = { method };
    if (data !== undefined) {
        options.headers = { "Content-Type": "application/json" };
        options.body = JSON.stringify(data);
    }

    let response;
    try {
        response = await fetch("/api" + path, options);
    } catch (error) {
        throw new Error("Сервер недоступен. Проверьте, запущена ли диспетчерская.", { cause: error });
    }

    if (response.status === 204) {
        return null;
    }
    const result = await response.json();
    if (!response.ok) {
        if (response.status === 401 && !allowUnauthorized) {
            showLogin(result.message);
        }
        throw new ApiError(response.status, result.message || "Не удалось выполнить запрос.");
    }
    return result;
}

function showLogin(message = "") {
    state.listSequence++;
    state.detailSequence++;
    state.reportSequence++;
    state.catalog = null;
    state.details = null;
    ui("requestDialog").close();
    ui("requestFormDialog").close();
    ui("workspace").hidden = true;
    ui("bootStatus").hidden = true;
    ui("loginScreen").hidden = false;
    ui("loginError").textContent = message;
    ui("password").value = "";
    ui("login").focus();
}

async function showWorkspace(actor) {
    ui("actorName").textContent = actor.displayName;
    ui("actorRole").textContent = actor.role === "ADMIN" ? "Администратор" : "Диспетчер";
    ui("workspaceError").textContent = "";
    ui("reportsError").textContent = "";
    showSection("journal");
    renderMetrics(null);
    ui("loginScreen").hidden = true;
    ui("bootStatus").hidden = true;
    ui("workspace").hidden = false;
    ui("filterForm").reset();
    ui("requestRows").replaceChildren();
    ui("pageCount").textContent = "";
    state.page = 1;
    state.filters = new URLSearchParams();
    try {
        await loadCatalog();
    } catch (error) {
        ui("workspaceError").textContent = error.message;
    }
    await refreshData();
}

function element(tag, value, className = "") {
    const node = document.createElement(tag);
    if (value !== undefined) {
        node.textContent = value;
    }
    if (className) {
        node.className = className;
    }
    return node;
}

function formatDate(value) {
    return value ? dateFormat.format(new Date(value)) : "—";
}

function address(building) {
    return building.street + ", " + building.houseNumber;
}

function statusBadge(status) {
    return element("span", statusNames[status], "status status-" + status.toLowerCase());
}

function fillOptions(select, items, placeholder, caption) {
    const options = items.map((item) => new Option(caption(item), item.id));
    select.replaceChildren(new Option(placeholder, ""), ...options);
}

async function loadCatalog() {
    if (state.catalog) {
        return;
    }
    const catalog = await api("/catalog");
    const categoryName = (category) => category.name;
    fillOptions(ui("filterBuilding"), catalog.buildings, "Все дома", address);
    fillOptions(ui("filterCategory"), catalog.categories, "Все типы", categoryName);
    fillOptions(ui("formBuilding"), catalog.buildings, "Выберите дом", address);
    fillOptions(ui("formCategory"), catalog.categories, "Выберите тип", categoryName);
    state.catalog = catalog;
}

function readFilters() {
    const filters = new URLSearchParams();
    const fields = {
        q: ui("filterSearch").value.trim(),
        status: ui("filterStatus").value,
        categoryId: ui("filterCategory").value,
        buildingId: ui("filterBuilding").value,
        sort: ui("filterSort").value
    };
    for (const [key, value] of Object.entries(fields)) {
        if (value) {
            filters.set(key, value);
        }
    }
    if (ui("filterOverdue").checked) {
        filters.set("overdue", "true");
    }
    return filters;
}

async function loadRequests() {
    if (ui("workspace").hidden) {
        return;
    }
    const sequence = ++state.listSequence;
    const query = new URLSearchParams(state.filters);
    query.set("page", state.page);
    query.set("size", state.pageSize);
    ui("listFeedback").textContent = "Загружаем заявки…";
    ui("prevPage").disabled = true;
    ui("nextPage").disabled = true;
    try {
        const page = await api("/requests?" + query);
        if (sequence !== state.listSequence) {
            return;
        }
        const lastPage = Math.max(1, Math.ceil(page.total / page.pageSize));
        if (page.page > lastPage) {
            state.page = lastPage;
            await loadRequests();
            return;
        }
        ui("requestRows").replaceChildren(...page.items.map(requestRow));
        ui("listFeedback").textContent = page.total ? "" : "По выбранным условиям заявок нет.";
        const start = (page.page - 1) * page.pageSize + 1;
        ui("pageCount").textContent = page.total
            ? "Показано " + start + "–" + (start + page.items.length - 1) + " из " + page.total
            : "Найдено: 0";
        ui("prevPage").disabled = page.page <= 1;
        ui("nextPage").disabled = page.page >= lastPage;
    } catch (error) {
        if (sequence === state.listSequence) {
            ui("requestRows").replaceChildren();
            ui("pageCount").textContent = "";
            ui("listFeedback").textContent = error.message;
        }
    }
}

function requestRow(request) {
    const row = element("tr");
    const number = element("td");
    const link = element("button", "№ " + request.id, "link-button");
    link.type = "button";
    link.setAttribute("aria-label", "Открыть заявку № " + request.id);
    link.addEventListener("click", () => void openDetails(request.id));
    number.append(link);

    const location = element("td", undefined, "table-address");
    location.append(element("strong", address(request.building) + ", кв. " + request.apartment),
        element("span", request.description, "table-description"));

    const status = element("td");
    status.append(statusBadge(request.status));
    const due = element("td", formatDate(request.dueAt), "table-date");
    if (request.overdue) {
        due.classList.add("late");
        due.append(element("span", "Просрочена", "late-label"));
    }
    row.append(number, location, element("td", request.category.name), status,
        due, element("td", formatDate(request.createdAt), "table-date"));
    return row;
}

async function openDetails(id) {
    const sequence = ++state.detailSequence;
    ui("workspaceError").textContent = "";
    try {
        const details = await api("/requests/" + id);
        if (sequence === state.detailSequence && !ui("workspace").hidden) {
            showDetails(details);
        }
    } catch (error) {
        if (!ui("workspace").hidden) {
            ui("workspaceError").textContent = error.message;
        }
    }
}

function showDetails(details) {
    state.details = details;
    const request = details.request;
    ui("requestTitle").textContent = "Заявка № " + request.id;
    ui("requestBadge").replaceChildren(statusBadge(request.status));
    ui("requestDescription").textContent = request.description;
    ui("detailError").textContent = "";
    const facts = [
        ["Адрес", address(request.building) + ", кв. " + request.apartment],
        ["Тип проблемы", request.category.name],
        ["Поступила", formatDate(request.createdAt)],
        ["Срок", formatDate(request.dueAt) + (request.overdue ? " · просрочена" : "")],
        ["Зарегистрировал", request.createdBy]
    ];
    if (request.closedAt) {
        facts.push(["Закрыта", formatDate(request.closedAt)]);
    }
    ui("requestFacts").replaceChildren(...facts.map(([label, value]) => {
        const fact = element("div");
        fact.append(element("dt", label), element("dd", value));
        return fact;
    }));

    ui("editRequest").hidden = !details.editable;
    ui("deleteRequest").hidden = !details.deletable;
    ui("statusForm").hidden = !details.nextStatuses.length;
    ui("newStatus").replaceChildren(new Option("Выберите статус", ""),
        ...details.nextStatuses.map((status) => new Option(statusNames[status], status)));
    ui("requestEvents").replaceChildren(...details.events.map(eventRow));
    if (!ui("requestDialog").open) {
        ui("requestDialog").showModal();
    }
}

function eventRow(event) {
    const labels = {
        CREATED: "Заявка зарегистрирована",
        EDITED: "Данные заявки изменены",
        STATUS_CHANGED: statusNames[event.fromStatus] + " → " + statusNames[event.toStatus],
        OVERDUE: "Срок исполнения истёк"
    };
    const item = element("li");
    item.append(element("strong", labels[event.type]),
        element("small", formatDate(event.happenedAt) + " · " + (event.author || "Система")));
    return item;
}

function showSection(section) {
    for (const name of ["journal", "reports"]) {
        const active = name === section;
        const button = ui(name + "Tab");
        ui(name + "View").hidden = !active;
        button.classList.toggle("active", active);
        if (active) {
            button.setAttribute("aria-current", "page");
        } else {
            button.removeAttribute("aria-current");
        }
    }
}

function renderMetrics(metrics) {
    ui("metricNew").textContent = metrics?.newCount ?? "—";
    ui("metricActive").textContent = metrics?.activeCount ?? "—";
    ui("metricOverdue").textContent = metrics?.overdueCount ?? "—";
    ui("metricResolved").textContent = metrics?.resolvedCount ?? "—";
}

function tableReport(id, values, colspan) {
    const body = ui(id);
    if (values.length === 0) {
        const row = element("tr");
        const cell = element("td", "Нет данных для отчёта.", "report-empty");
        cell.colSpan = colspan;
        row.append(cell);
        body.replaceChildren(row);
        return;
    }

    body.replaceChildren(...values.map((fields) => {
        const row = element("tr");
        for (const field of fields) {
            const cell = element("td");
            if (field instanceof Node) {
                cell.append(field);
            } else {
                cell.textContent = field;
            }
            row.append(cell);
        }
        return row;
    }));
}

async function loadReports() {
    if (ui("workspace").hidden) {
        return;
    }
    const sequence = ++state.reportSequence;
    try {
        const reports = await api("/reports");
        if (sequence !== state.reportSequence) {
            return;
        }
        ui("reportsError").textContent = "";
        renderMetrics(reports.metrics);
        tableReport("reportStatuses", reports.rows.statuses.map((row) =>
            [statusBadge(row.status), row.total, row.overdue]), 3);
        tableReport("reportCategories", reports.rows.categories.map((row) =>
            [row.category, row.total, row.overdue, row.averageHours?.toLocaleString("ru-RU") ?? "—"]), 4);
        tableReport("reportBuildings", reports.rows.buildings.map((row) =>
            [row.address, row.total, row.open, row.overdue]), 4);
    } catch (error) {
        if (sequence === state.reportSequence) {
            ui("reportsError").textContent = error.message;
        }
    }
}

function refreshData() {
    return Promise.all([loadRequests(), loadReports()]);
}

async function showForm(request = null) {
    ui("workspaceError").textContent = "";
    try {
        await loadCatalog();
        if (ui("workspace").hidden) {
            return;
        }
        state.edit = request;
        ui("requestForm").reset();
        ui("requestFormTitle").textContent = request ? "Редактирование заявки № " + request.id : "Новая заявка";
        ui("formError").textContent = "";
        if (request) {
            ui("formBuilding").value = request.building.id;
            ui("formApartment").value = request.apartment;
            ui("formCategory").value = request.category.id;
            ui("formDescription").value = request.description;
            ui("requestDialog").close();
        }
        if (!ui("requestFormDialog").open) {
            ui("requestFormDialog").showModal();
        }
    } catch (error) {
        ui("workspaceError").textContent = error.message;
    }
}

ui("filterForm").addEventListener("submit", (event) => {
    event.preventDefault();
    state.filters = readFilters();
    state.page = 1;
    void loadRequests();
});
ui("resetFilters").addEventListener("click", () => {
    ui("filterForm").reset();
    state.filters = new URLSearchParams();
    state.page = 1;
    void loadRequests();
});
ui("prevPage").addEventListener("click", () => {
    state.page--;
    void loadRequests();
});
ui("nextPage").addEventListener("click", () => {
    state.page++;
    void loadRequests();
});
ui("refreshRequests").addEventListener("click", () => void refreshData());
ui("refreshReports").addEventListener("click", () => void loadReports());
ui("journalTab").addEventListener("click", () => {
    showSection("journal");
    void refreshData();
});
ui("reportsTab").addEventListener("click", () => {
    showSection("reports");
    void loadReports();
});
ui("newRequest").addEventListener("click", () => void showForm());
ui("editRequest").addEventListener("click", () => void showForm(state.details.request));

for (const button of document.querySelectorAll("[data-close]")) {
    button.addEventListener("click", () => ui(button.dataset.close).close());
}

ui("requestForm").addEventListener("submit", async (event) => {
    event.preventDefault();
    ui("formError").textContent = "";
    ui("saveRequest").disabled = true;
    const edit = state.edit;
    const fields = {
        buildingId: Number(ui("formBuilding").value),
        apartment: ui("formApartment").valueAsNumber,
        categoryId: Number(ui("formCategory").value),
        description: ui("formDescription").value
    };
    try {
        const details = edit
            ? await api("/requests/" + edit.id, "PUT", { version: edit.version, fields })
            : await api("/requests", "POST", fields);
        if (ui("requestFormDialog").open) {
            ui("requestFormDialog").close();
            showDetails(details);
        }
        await refreshData();
    } catch (error) {
        ui("formError").textContent = error.message;
    } finally {
        ui("saveRequest").disabled = false;
    }
});

ui("statusForm").addEventListener("submit", async (event) => {
    event.preventDefault();
    const request = state.details.request;
    ui("detailError").textContent = "";
    ui("saveStatus").disabled = true;
    try {
        const details = await api("/requests/" + request.id + "/status", "POST", {
            version: request.version,
            status: ui("newStatus").value
        });
        if (ui("requestDialog").open && state.details.request.id === request.id) {
            showDetails(details);
        }
        await refreshData();
    } catch (error) {
        ui("detailError").textContent = error.message;
    } finally {
        ui("saveStatus").disabled = false;
    }
});

ui("deleteRequest").addEventListener("click", async () => {
    const request = state.details.request;
    if (!window.confirm("Удалить отменённую заявку № " + request.id + " и её историю?")) {
        return;
    }
    ui("detailError").textContent = "";
    ui("deleteRequest").disabled = true;
    try {
        await api("/requests/" + request.id + "?version=" + request.version, "DELETE");
        if (ui("requestDialog").open && state.details.request.id === request.id) {
            ui("requestDialog").close();
        }
        await refreshData();
    } catch (error) {
        ui("detailError").textContent = error.message;
    } finally {
        ui("deleteRequest").disabled = false;
    }
});

ui("loginForm").addEventListener("submit", async (event) => {
    event.preventDefault();
    ui("loginError").textContent = "";
    const button = ui("loginButton");
    button.disabled = true;
    try {
        const actor = await api("/login", "POST", {
            login: ui("login").value,
            password: ui("password").value
        }, true);
        ui("password").value = "";
        await showWorkspace(actor);
    } catch (error) {
        ui("loginError").textContent = error.message;
    } finally {
        button.disabled = false;
    }
});

ui("logout").addEventListener("click", async (event) => {
    event.currentTarget.disabled = true;
    try {
        await api("/logout", "POST");
        showLogin();
    } catch (error) {
        const feedback = ui("reportsView").hidden ? "workspaceError" : "reportsError";
        ui(feedback).textContent = error.message;
    } finally {
        ui("logout").disabled = false;
    }
});

async function start() {
    try {
        const actor = await api("/session", "GET", undefined, true);
        await showWorkspace(actor);
    } catch (error) {
        showLogin(error.status === 401 ? "" : error.message);
    }
}

void start();
