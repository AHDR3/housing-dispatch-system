package bntu.dto;

import bntu.model.Building;
import bntu.model.IssueCategory;

import java.util.List;

public record Catalog(List<Building> buildings, List<IssueCategory> categories) {
}
