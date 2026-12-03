package bntu.service;

import bntu.dto.Actor;
import bntu.dto.ReportData;
import bntu.model.ReportType;

public interface ReportService {

    ReportData load(Actor actor);

    String csv(Actor actor, ReportType type);
}
