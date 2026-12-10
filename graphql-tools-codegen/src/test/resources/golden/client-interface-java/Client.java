package com.example;

import com.example.model.AddBook;
import com.example.model.AddBookAddBook;
import com.example.model.BookCount;
import com.example.model.BookInput;
import com.example.model.Books;
import com.example.model.BooksBooks;
import com.example.model.CreatePost;
import com.example.model.CreatePostCreatePost;
import com.example.model.FindNode;
import com.example.model.FindNodeNode;
import com.example.model.GetBook;
import com.example.model.GetBookBook;
import com.example.model.GetUser;
import com.example.model.GetUserUser;
import com.example.model.Matrix;
import com.example.model.NullableTitles;
import com.example.model.PostFilter;
import com.example.model.Search;
import com.example.model.SearchSearch;
import com.example.model.ShelfView;
import com.example.model.ShelfViewShelf;
import com.example.model.Status;
import com.example.model.Titles;
import com.example.model.TopStatus;
import com.example.model.Updated;
import com.example.model.Viewer;
import com.example.model.ViewerData;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;
import java.time.OffsetDateTime;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The declarative client of the operations: one method for each operation, which the annotation processor of the client checks against the schema.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@GraphQLClient(
        schema = "models"
)
public interface Client {
    /**
     * Runs the query {@code GetBook}.
     */
    @GraphQLOperation(GetBook.DOCUMENT)
    @Nullable GetBookBook getBook(String id);

    /**
     * Runs the query {@code ShelfView}.
     */
    @GraphQLOperation(ShelfView.DOCUMENT)
    @Nullable ShelfViewShelf shelfView(String name);

    /**
     * Runs the query {@code Books}.
     */
    @GraphQLOperation(Books.DOCUMENT)
    List<BooksBooks> books(InputValue<Status> status, InputValue<Integer> first, boolean withAuthor);

    /**
     * Runs the mutation {@code AddBook}.
     */
    @GraphQLOperation(AddBook.DOCUMENT)
    AddBookAddBook addBook(BookInput input, InputValue<Boolean> dryRun);

    /**
     * Runs the query {@code FindNode}.
     */
    @GraphQLOperation(FindNode.DOCUMENT)
    @Nullable FindNodeNode findNode(String id);

    /**
     * Runs the mutation {@code CreatePost}.
     */
    @GraphQLOperation(CreatePost.DOCUMENT)
    CreatePostCreatePost createPost(String title, InputValue<String> body);

    /**
     * Runs the query {@code BookCount}.
     */
    @GraphQLOperation(BookCount.DOCUMENT)
    int bookCount();

    /**
     * Runs the query {@code Titles}.
     */
    @GraphQLOperation(Titles.DOCUMENT)
    List<String> titles();

    /**
     * Runs the query {@code NullableTitles}.
     */
    @GraphQLOperation(NullableTitles.DOCUMENT)
    List<@Nullable String> nullableTitles();

    /**
     * Runs the query {@code Matrix}.
     */
    @GraphQLOperation(Matrix.DOCUMENT)
    List<List<Integer>> matrix();

    /**
     * Runs the query {@code Updated}.
     */
    @GraphQLOperation(Updated.DOCUMENT)
    @Nullable OffsetDateTime updated();

    /**
     * Runs the query {@code TopStatus}.
     */
    @GraphQLOperation(TopStatus.DOCUMENT)
    Status topStatus();

    /**
     * Runs the query {@code Search}.
     */
    @GraphQLOperation(Search.DOCUMENT)
    List<SearchSearch> search(String text, InputValue<PostFilter> filter);

    /**
     * Runs the query {@code GetUser}.
     */
    @GraphQLOperation(GetUser.DOCUMENT)
    @Nullable GetUserUser getUser(String id, InputValue<Boolean> withPosts, InputValue<Integer> first);

    /**
     * Runs the query {@code Viewer}.
     */
    @GraphQLOperation(Viewer.DOCUMENT)
    ViewerData viewer();
}
