package example

abstract class InheritedBase : QueryContract {

    override suspend fun inheritedValue(): String = "inherited"

}
