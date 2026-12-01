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
    ui("loginScreen").hidden = true;
    ui("bootStatus").hidden = true;
    ui("workspace").hidden = false;
    await loadRequests();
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

async function loadRequests() {
    ui("listFeedback").textContent = "Загружаем заявки…";
    try {
        const page = await api("/requests");
        const rows = page.items.map((request) => {
            const row = element("tr");
            const status = element("td");
            status.append(statusBadge(request.status));
            row.append(element("td", request.id), element("td", address(request.building) + ", кв. " + request.apartment),
                element("td", request.category.name), status, element("td", formatDate(request.dueAt)));
            return row;
        });
        ui("requestRows").replaceChildren(...rows);
        ui("listFeedback").textContent = rows.length ? "" : "Заявок пока нет.";
    } catch (error) {
        ui("listFeedback").textContent = error.message;
    }
}

ui("loginForm").addEventListener("submit", async (event) => {
    event.preventDefault();
    ui("loginError").textContent = "";
    const button = event.submitter;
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
        ui("workspaceError").textContent = error.message;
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
