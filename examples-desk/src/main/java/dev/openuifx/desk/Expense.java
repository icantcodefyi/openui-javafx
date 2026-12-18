package dev.openuifx.desk;

import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/** One expense claim. The status and note change as the claim is reviewed. */
public final class Expense {
    private final String id;
    private final String date;
    private final String person;
    private final String merchant;
    private final String category;
    private final double amount;
    private final StringProperty status = new SimpleStringProperty("Pending");
    private final StringProperty note = new SimpleStringProperty("");

    public Expense(String id, String date, String person, String merchant, String category, double amount) {
        this.id = id;
        this.date = date;
        this.person = person;
        this.merchant = merchant;
        this.category = category;
        this.amount = amount;
    }

    public String id() { return id; }
    public String date() { return date; }
    public String person() { return person; }
    public String merchant() { return merchant; }
    public String category() { return category; }
    public double amount() { return amount; }
    public StringProperty statusProperty() { return status; }
    public StringProperty noteProperty() { return note; }
    public boolean isPending() { return "Pending".equals(status.get()); }
}
