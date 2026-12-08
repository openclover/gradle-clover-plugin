package library;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ShelfTest {
    @Test
    public void holdsBooks() {
        Shelf shelf = new Shelf();
        shelf.add(new Book("Dune"));
        assertEquals(1, shelf.size());
    }
}
