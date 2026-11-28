package bntu.dao;

import bntu.dto.Catalog;
import bntu.model.IssueCategory;

import java.util.Optional;

public interface CatalogDao {

    Catalog getCatalog();

    boolean buildingExists(long id);

    Optional<IssueCategory> findCategory(long id);
}
