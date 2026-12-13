package example;

import jakarta.inject.Singleton;

@Singleton
public class BothResolvers implements NovelContract, WriterContract {

    @Override
    public String bookExtra(Novel novel) {
        return "b-" + novel.getTitle();
    }

    @Override
    public String authorExtra(Writer writer) {
        return "a-" + writer.getName();
    }

}
