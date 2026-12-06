package example

import jakarta.inject.Singleton

@Singleton
class UserResolver implements UserContract {

    @Override
    String gravatar(User user) {
        null
    }

}
