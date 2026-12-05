package bntu.model;

public record Building(long id, String street, String houseNumber) {

    public String address() {
        return street + ", " + houseNumber;
    }
}
