package example;

import jakarta.inject.Singleton;

@Singleton
public class UserResolver implements UserContract {

    @Override
    public String gravatar(User user) {
        return null;
    }

}
