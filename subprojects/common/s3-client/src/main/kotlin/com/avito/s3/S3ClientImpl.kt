package com.avito.s3

import aws.sdk.kotlin.services.s3.model.DeleteObjectRequest
import aws.sdk.kotlin.services.s3.model.GetObjectRequest
import aws.sdk.kotlin.services.s3.model.PutObjectRequest
import aws.sdk.kotlin.services.s3.paginators.listObjectsV2Paginated
import aws.smithy.kotlin.runtime.content.asByteStream
import aws.smithy.kotlin.runtime.content.writeToFile
import com.avito.android.Result
import com.avito.s3.listener.OperationsListener
import java.io.File
import java.net.URI
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.Duration
import java.time.Instant
import aws.sdk.kotlin.services.s3.S3Client as AWS_S3Client

internal class S3ClientImpl(
    private val endpointUrl: URL,
    private val awsS3client: AWS_S3Client,
    private val operationsListener: OperationsListener? = null,
) : S3Client {
    override suspend fun putObject(
        key: String,
        objekt: File,
    ): Result<URL> = executeS3Operation(OperationType.PUT_OBJECT) {
        if (!objekt.exists()) {
            throw IllegalArgumentException("File does not exist: ${objekt.absolutePath}")
        }

        awsS3client.putObject(
            PutObjectRequest {
                this.key = key
                this.metadata = emptyMap()
                this.body = objekt.asByteStream()
            }
        )
        encodedObjectUrl(key)
    }

    override suspend fun getObject(key: String, destination: File): Result<Unit> =
        executeS3Operation(OperationType.GET_OBJECT) {
            val target = destination.toPath().toAbsolutePath()
            val temp = Files.createTempFile(target.parent, ".s3-", ".part")
            try {
                val request = GetObjectRequest {
                    this.key = key
                }
                awsS3client.getObject(request) { response ->
                    val body = response.body
                    if (body == null) {
                        check(response.contentLength == 0L) { "S3 returned no object body" }
                    } else {
                        body.writeToFile(temp)
                    }
                }
                try {
                    Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temp, target, REPLACE_EXISTING)
                }
            } finally {
                Files.deleteIfExists(temp)
            }
        }

    override suspend fun deleteObject(key: String): Result<Unit> =
        executeS3Operation(OperationType.DELETE_OBJECT) {
            awsS3client.deleteObject(DeleteObjectRequest { this.key = key })
        }

    override suspend fun listObjects(prefix: String): Result<List<String>> =
        executeS3Operation(OperationType.LIST_OBJECTS) {
            val keys = mutableListOf<String>()
            val pages = awsS3client.listObjectsV2Paginated {
                this.prefix = prefix
            }
            pages.collect { page ->
                check(page.isTruncated != true || !page.nextContinuationToken.isNullOrEmpty()) {
                    "Truncated S3 listing has no continuation token"
                }
                page.contents.orEmpty().mapTo(keys) { requireNotNull(it.key) }
            }
            keys
        }

    private fun encodedObjectUrl(key: String): URL {
        val base = endpointUrl.toURI()
        return URI(base.scheme, base.authority, "${base.path}/$key", null, null).toURL()
    }

    private suspend fun <T> executeS3Operation(s3OperationType: OperationType, block: suspend () -> T): Result<T> {
        val operationStartTime = Instant.now()
        val result = Result.tryCatch {
            block.invoke()
        }
        val operationDuration = Duration.between(operationStartTime, Instant.now())
        return result.onSuccess {
            operationsListener?.onOperationSuccess(
                operationName = s3OperationType.operationName,
                duration = operationDuration,
            )
        }.onFailure {
            operationsListener?.onOperationFailure(
                throwable = it,
                operationName = s3OperationType.operationName,
                duration = operationDuration,
            )
        }
    }
}
