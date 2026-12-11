package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(ChapterGraph.class)
public class ChapterModel implements ChapterGraph {

    private final String title;
    private final int wordCount;

    public ChapterModel(String title, int wordCount) {
        this.title = title;
        this.wordCount = wordCount;
    }

    @Override
    public String getTitle() {
        return title;
    }

    public int getWordCount() {
        return wordCount;
    }

}
