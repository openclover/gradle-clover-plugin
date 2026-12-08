package library;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class BookTest {
    @Test
    public void hasTitle() {
        assertEquals("Dune", new Book("Dune").getTitle());
    }
}
