package com.avito.s3

internal enum class OperationType(
    val operationName: String
) {
    PUT_OBJECT("put"),
    GET_OBJECT("get"),
    LIST_OBJECTS("list"),
}
