package bntu.service;

final class CsvTable {
    private final StringBuilder text = new StringBuilder("\uFEFF");

    void row(Object... fields) {
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) {
                text.append(';');
            }
            String field = fields[i] == null ? "" : fields[i].toString();
            if (!field.isEmpty() && "=+-@\t\r\n".indexOf(field.charAt(0)) >= 0) {
                field = "'" + field;
            }
            text.append('"').append(field.replace("\"", "\"\"")).append('"');
        }
        text.append("\r\n");
    }

    @Override
    public String toString() {
        return text.toString();
    }
}
