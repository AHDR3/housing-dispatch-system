package bntu.dto;

import bntu.model.RequestStatus;

import java.math.BigDecimal;
import java.util.List;

public record ReportRows(List<StatusRow> statuses, List<CategoryRow> categories, List<BuildingRow> buildings) {

    public record StatusRow(RequestStatus status, long total, long overdue) {
    }

    public record CategoryRow(String category, long total, long overdue, BigDecimal averageHours) {
    }

    public record BuildingRow(String address, long total, long open, long overdue) {
    }
}
