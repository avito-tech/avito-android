package com.avito.s3

import com.avito.android.Result
import java.io.File
import java.net.URL

public class S3PrefixClient(
    private val delegate: S3Client,
    private val objectsPrefix: String,
) : S3Client {
    override suspend fun putObject(key: String, objekt: File): Result<URL> {
        return delegate.putObject("$objectsPrefix/$key", objekt)
    }

    override suspend fun getObject(key: String, destination: File): Result<Unit> =
        delegate.getObject("$objectsPrefix/$key", destination)

    override suspend fun deleteObject(key: String): Result<Unit> =
        delegate.deleteObject("$objectsPrefix/$key")

    override suspend fun listObjects(prefix: String): Result<List<String>> =
        delegate.listObjects("$objectsPrefix/$prefix").map { keys ->
            keys.map { it.removePrefix("$objectsPrefix/") }
        }
}
