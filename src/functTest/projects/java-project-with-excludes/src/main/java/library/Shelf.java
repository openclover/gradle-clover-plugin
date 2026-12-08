package library;

import java.util.ArrayList;
import java.util.List;

public class Shelf {
    private final List<Book> books = new ArrayList<>();

    public void add(Book book) {
        books.add(book);
    }

    public int size() {
        return books.size();
    }
}
