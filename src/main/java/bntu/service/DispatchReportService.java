package bntu.service;

import bntu.dao.ReportDao;
import bntu.dto.Actor;
import bntu.dto.ReportData;
import bntu.dto.ReportRows;
import bntu.exception.AuthenticationException;
import bntu.model.ReportType;
import bntu.model.RequestStatus;

import java.math.BigDecimal;
import java.util.EnumMap;

public final class DispatchReportService implements ReportService {
    private final ReportDao reports;

    public DispatchReportService(ReportDao reports) {
        this.reports = reports;
    }

    @Override
    public ReportData load(Actor actor) {
        requireActor(actor);
        ReportRows rows = reports.readAll();
        var counts = new EnumMap<RequestStatus, Long>(RequestStatus.class);
        long overdue = 0;
        for (var row : rows.statuses()) {
            counts.put(row.status(), row.total());
            overdue += row.overdue();
        }

        return new ReportData(rows, new ReportData.Metrics(
                counts.getOrDefault(RequestStatus.NEW, 0L), counts.getOrDefault(RequestStatus.IN_PROGRESS, 0L),
                overdue, counts.getOrDefault(RequestStatus.RESOLVED, 0L)));
    }

    @Override
    public String csv(Actor actor, ReportType type) {
        requireActor(actor);
        ReportRows rows = reports.readAll();
        CsvTable csv = new CsvTable();
        switch (type) {
            case STATUS -> {
                csv.row("Статус", "Заявок", "Просрочено");
                for (var row : rows.statuses()) {
                    csv.row(row.status().label(), row.total(), row.overdue());
                }
            }
            case CATEGORY -> {
                csv.row("Тип проблемы", "Заявок", "Просрочено", "Среднее время выполнения, ч");
                for (var row : rows.categories()) {
                    BigDecimal average = row.averageHours();
                    csv.row(row.category(), row.total(), row.overdue(),
                            average == null ? "" : average.toPlainString().replace('.', ','));
                }
            }
            case BUILDING -> {
                csv.row("Адрес", "Заявок", "Открыто", "Просрочено");
                for (var row : rows.buildings()) {
                    csv.row(row.address(), row.total(), row.open(), row.overdue());
                }
            }
        }
        return csv.toString();
    }

    private static void requireActor(Actor actor) {
        if (actor == null) {
            throw new AuthenticationException("Войдите в систему.");
        }
    }
}
