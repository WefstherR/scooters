package cl.recibos.app.data.sync

/** Error explicado para el usuario. Si [retryable], se vuelve a intentar solo más tarde. */
class SyncException(message: String, val retryable: Boolean = false) : Exception(message)
