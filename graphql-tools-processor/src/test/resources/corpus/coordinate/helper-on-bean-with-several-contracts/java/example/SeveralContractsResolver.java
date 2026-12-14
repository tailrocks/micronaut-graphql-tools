package example;

import jakarta.inject.Singleton;

@Singleton
public class SeveralContractsResolver implements BookWithAuthorContract, AuthorContract {

    @Override
    public String summary(BookWithAuthor book) {
        return "Summary of " + book.getTitle();
    }

    @Override
    public String bio(Author author) {
        return "Bio of " + author.getName();
    }

    public String format(String text) {
        return text;
    }

}
