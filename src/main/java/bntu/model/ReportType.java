package bntu.model;

public enum ReportType {
    STATUS("requests-by-status.csv"),
    CATEGORY("requests-by-category.csv"),
    BUILDING("requests-by-building.csv");

    private final String fileName;

    ReportType(String fileName) {
        this.fileName = fileName;
    }

    public String fileName() {
        return fileName;
    }
}
