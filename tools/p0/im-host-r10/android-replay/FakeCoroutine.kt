package kotlinx.coroutines

fun Unit.launch(action: () -> Unit) = action()
