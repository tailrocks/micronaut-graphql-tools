package example

import jakarta.inject.Singleton

@Singleton
class UserResolver : UserContract {

    override fun gravatar(user: User): String? = null

}
