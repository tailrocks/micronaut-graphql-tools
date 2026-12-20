package com.example;

import com.example.model.AddBook;
import com.example.model.AddBookAddBook;
import com.example.model.AddBookVariables;
import com.example.model.BookCount;
import com.example.model.BookCountVariables;
import com.example.model.BookInput;
import com.example.model.Books;
import com.example.model.BooksBooks;
import com.example.model.BooksVariables;
import com.example.model.CreatePost;
import com.example.model.CreatePostCreatePost;
import com.example.model.CreatePostVariables;
import com.example.model.FindNode;
import com.example.model.FindNodeNode;
import com.example.model.FindNodeVariables;
import com.example.model.GetBook;
import com.example.model.GetBookBook;
import com.example.model.GetBookVariables;
import com.example.model.GetUser;
import com.example.model.GetUserUser;
import com.example.model.GetUserVariables;
import com.example.model.Matrix;
import com.example.model.MatrixVariables;
import com.example.model.NullableTitles;
import com.example.model.NullableTitlesVariables;
import com.example.model.PostFilter;
import com.example.model.Search;
import com.example.model.SearchSearch;
import com.example.model.SearchVariables;
import com.example.model.ShelfView;
import com.example.model.ShelfViewShelf;
import com.example.model.ShelfViewVariables;
import com.example.model.Status;
import com.example.model.Titles;
import com.example.model.TitlesVariables;
import com.example.model.TopStatus;
import com.example.model.TopStatusVariables;
import com.example.model.Updated;
import com.example.model.UpdatedVariables;
import com.example.model.Viewer;
import com.example.model.ViewerData;
import com.example.model.ViewerVariables;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.InputValue;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The operations of the client as a class: one method for each operation, and a method with the suffix {@code Async} that returns a
 * {@code CompletableFuture}, which send the request classes with the {@code GraphQLHttpClient} that the constructor takes.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public final class ClientOperations {
    private final GraphQLHttpClient client;

    /**
     * Creates the operations over a client.
     *
     * @param client the client that sends every operation; it is not closed by this class
     */
    public ClientOperations(GraphQLHttpClient client) {
        this.client = Objects.requireNonNull(client, "client");
    }

    /**
     * Runs the query {@code GetBook} and returns its payload.
     */
    public @Nullable GetBookBook getBook(String id) {
        return this.client.executeBlocking(new GetBook(new GetBookVariables(id))).dataOrThrow();
    }

    /**
     * Runs the query {@code GetBook} without blocking: the future completes with its payload.
     */
    public CompletableFuture<@Nullable GetBookBook> getBookAsync(String id) {
        return dataOf(this.client.executeAsync(new GetBook(new GetBookVariables(id))));
    }

    /**
     * Runs the query {@code ShelfView} and returns its payload.
     */
    public @Nullable ShelfViewShelf shelfView(String name) {
        return this.client.executeBlocking(new ShelfView(new ShelfViewVariables(name))).dataOrThrow();
    }

    /**
     * Runs the query {@code ShelfView} without blocking: the future completes with its payload.
     */
    public CompletableFuture<@Nullable ShelfViewShelf> shelfViewAsync(String name) {
        return dataOf(this.client.executeAsync(new ShelfView(new ShelfViewVariables(name))));
    }

    /**
     * Runs the query {@code Books} and returns its payload.
     */
    public List<BooksBooks> books(InputValue<Status> status, InputValue<Integer> first, boolean withAuthor) {
        return this.client.executeBlocking(new Books(new BooksVariables(status, first, withAuthor))).dataOrThrow();
    }

    /**
     * Runs the query {@code Books} without blocking: the future completes with its payload.
     */
    public CompletableFuture<List<BooksBooks>> booksAsync(InputValue<Status> status, InputValue<Integer> first, boolean withAuthor) {
        return dataOf(this.client.executeAsync(new Books(new BooksVariables(status, first, withAuthor))));
    }

    /**
     * Runs the mutation {@code AddBook} and returns its payload.
     */
    public AddBookAddBook addBook(BookInput input, InputValue<Boolean> dryRun) {
        return this.client.executeBlocking(new AddBook(new AddBookVariables(input, dryRun))).dataOrThrow();
    }

    /**
     * Runs the mutation {@code AddBook} without blocking: the future completes with its payload.
     */
    public CompletableFuture<AddBookAddBook> addBookAsync(BookInput input, InputValue<Boolean> dryRun) {
        return dataOf(this.client.executeAsync(new AddBook(new AddBookVariables(input, dryRun))));
    }

    /**
     * Runs the query {@code FindNode} and returns its payload.
     */
    public @Nullable FindNodeNode findNode(String id) {
        return this.client.executeBlocking(new FindNode(new FindNodeVariables(id))).dataOrThrow();
    }

    /**
     * Runs the query {@code FindNode} without blocking: the future completes with its payload.
     */
    public CompletableFuture<@Nullable FindNodeNode> findNodeAsync(String id) {
        return dataOf(this.client.executeAsync(new FindNode(new FindNodeVariables(id))));
    }

    /**
     * Runs the mutation {@code CreatePost} and returns its payload.
     */
    public CreatePostCreatePost createPost(String title, InputValue<String> body) {
        return this.client.executeBlocking(new CreatePost(new CreatePostVariables(title, body))).dataOrThrow();
    }

    /**
     * Runs the mutation {@code CreatePost} without blocking: the future completes with its payload.
     */
    public CompletableFuture<CreatePostCreatePost> createPostAsync(String title, InputValue<String> body) {
        return dataOf(this.client.executeAsync(new CreatePost(new CreatePostVariables(title, body))));
    }

    /**
     * Runs the query {@code BookCount} and returns its payload.
     */
    public int bookCount() {
        return this.client.executeBlocking(new BookCount(new BookCountVariables())).dataOrThrow();
    }

    /**
     * Runs the query {@code BookCount} without blocking: the future completes with its payload.
     */
    public CompletableFuture<Integer> bookCountAsync() {
        return dataOf(this.client.executeAsync(new BookCount(new BookCountVariables())));
    }

    /**
     * Runs the query {@code Titles} and returns its payload.
     */
    public List<String> titles() {
        return this.client.executeBlocking(new Titles(new TitlesVariables())).dataOrThrow();
    }

    /**
     * Runs the query {@code Titles} without blocking: the future completes with its payload.
     */
    public CompletableFuture<List<String>> titlesAsync() {
        return dataOf(this.client.executeAsync(new Titles(new TitlesVariables())));
    }

    /**
     * Runs the query {@code NullableTitles} and returns its payload.
     */
    public List<@Nullable String> nullableTitles() {
        return this.client.executeBlocking(new NullableTitles(new NullableTitlesVariables())).dataOrThrow();
    }

    /**
     * Runs the query {@code NullableTitles} without blocking: the future completes with its payload.
     */
    public CompletableFuture<List<@Nullable String>> nullableTitlesAsync() {
        return dataOf(this.client.executeAsync(new NullableTitles(new NullableTitlesVariables())));
    }

    /**
     * Runs the query {@code Matrix} and returns its payload.
     */
    public List<List<Integer>> matrix() {
        return this.client.executeBlocking(new Matrix(new MatrixVariables())).dataOrThrow();
    }

    /**
     * Runs the query {@code Matrix} without blocking: the future completes with its payload.
     */
    public CompletableFuture<List<List<Integer>>> matrixAsync() {
        return dataOf(this.client.executeAsync(new Matrix(new MatrixVariables())));
    }

    /**
     * Runs the query {@code Updated} and returns its payload.
     */
    public @Nullable OffsetDateTime updated() {
        return this.client.executeBlocking(new Updated(new UpdatedVariables())).dataOrThrow();
    }

    /**
     * Runs the query {@code Updated} without blocking: the future completes with its payload.
     */
    public CompletableFuture<@Nullable OffsetDateTime> updatedAsync() {
        return dataOf(this.client.executeAsync(new Updated(new UpdatedVariables())));
    }

    /**
     * Runs the query {@code TopStatus} and returns its payload.
     */
    public Status topStatus() {
        return this.client.executeBlocking(new TopStatus(new TopStatusVariables())).dataOrThrow();
    }

    /**
     * Runs the query {@code TopStatus} without blocking: the future completes with its payload.
     */
    public CompletableFuture<Status> topStatusAsync() {
        return dataOf(this.client.executeAsync(new TopStatus(new TopStatusVariables())));
    }

    /**
     * Runs the query {@code Search} and returns its payload.
     */
    public List<SearchSearch> search(String text, InputValue<PostFilter> filter) {
        return this.client.executeBlocking(new Search(new SearchVariables(text, filter))).dataOrThrow();
    }

    /**
     * Runs the query {@code Search} without blocking: the future completes with its payload.
     */
    public CompletableFuture<List<SearchSearch>> searchAsync(String text, InputValue<PostFilter> filter) {
        return dataOf(this.client.executeAsync(new Search(new SearchVariables(text, filter))));
    }

    /**
     * Runs the query {@code GetUser} and returns its payload.
     */
    public @Nullable GetUserUser getUser(String id, InputValue<Boolean> withPosts, InputValue<Integer> first) {
        return this.client.executeBlocking(new GetUser(new GetUserVariables(id, withPosts, first))).dataOrThrow();
    }

    /**
     * Runs the query {@code GetUser} without blocking: the future completes with its payload.
     */
    public CompletableFuture<@Nullable GetUserUser> getUserAsync(String id, InputValue<Boolean> withPosts, InputValue<Integer> first) {
        return dataOf(this.client.executeAsync(new GetUser(new GetUserVariables(id, withPosts, first))));
    }

    /**
     * Runs the query {@code Viewer} and returns its payload.
     */
    public ViewerData viewer() {
        return this.client.executeBlocking(new Viewer(new ViewerVariables())).dataOrThrow();
    }

    /**
     * Runs the query {@code Viewer} without blocking: the future completes with its payload.
     */
    public CompletableFuture<ViewerData> viewerAsync() {
        return dataOf(this.client.executeAsync(new Viewer(new ViewerVariables())));
    }

    /**
     * The future of the data of the response that {@code source} completes with: the data, or the exception of {@code dataOrThrow};
     * a failure of the source as it is, without {@code CompletionException}. Whatever completes the result first, a cancel or a timeout
     * included, cancels the source, which stops the call.
     */
    private static <T> CompletableFuture<T> dataOf(CompletableFuture<GraphQLResponse<T>> source) {
        CompletableFuture<T> result = new CompletableFuture<>();
        source.whenComplete((response, failure) -> {
            if (failure != null) {
                result.completeExceptionally(failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure);
                return;
            }
            try {
                result.complete(response.dataOrThrow());
            } catch (RuntimeException e) {
                result.completeExceptionally(e);
            }
        });
        result.whenComplete((value, failure) -> source.cancel(true));
        return result;
    }
}
