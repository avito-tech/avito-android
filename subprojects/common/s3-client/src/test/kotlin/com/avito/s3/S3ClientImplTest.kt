package com.avito.s3

import aws.sdk.kotlin.services.s3.model.PutObjectResponse
import aws.sdk.kotlin.services.s3.model.S3Exception
import com.avito.android.Result
import com.avito.s3.listener.OperationsListener
import com.google.common.truth.Truth.assertThat
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpHandler
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.isA
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.time.Duration
import aws.sdk.kotlin.services.s3.S3Client as AWS_S3Client

class S3ClientImplTest {

    @TempDir
    lateinit var tempDir: File

    private val testFile: File by lazy {
        tempDir.resolve("test.txt").apply { writeText("Test content for S3 upload") }
    }
    private var httpServer: HttpServer? = null
    private lateinit var s3Client: S3Client
    private lateinit var config: S3ClientConfig
    private lateinit var mockOperationsListener: OperationsListener

    @BeforeEach
    fun setUp() = runTest {
        config = S3ClientConfig(
            region = "us-east-1",
            endpointUrl = URI("https://example.com/test-bucket").toURL(),
            accessKeyId = "test-access-key",
            secretAccessKey = "test-secret-key",
            httpClientConfig = S3ClientConfig.HttpClientConfig(
                maxConcurrency = 10u,
                connectionIdleTimeout = Duration.ofSeconds(30)
            )
        )

        mockOperationsListener = mock<OperationsListener>()
        val mockAwsS3Client = mock<AWS_S3Client>()
        whenever(mockAwsS3Client.putObject(any())).thenReturn(PutObjectResponse {})
        s3Client = S3ClientImpl(config.endpointUrl, mockAwsS3Client, mockOperationsListener)
    }

    @AfterEach
    fun stopServer() {
        httpServer?.stop(0)
    }

    @Test
    fun `putObject - returns Success with correct URL when upload succeeds`() = runTest {
        val key = "prefix/test-file.txt"

        val result = s3Client.putObject(key, testFile)
        result.printToConsole()

        assertThat(result).isInstanceOf(Result.Success::class.java)
        val success = result as Result.Success

        assertThat(success.value.toString()).isEqualTo("${config.endpointUrl}/$key")
    }

    @Test
    fun `putObject - returns Failure when file does not exist`() = runTest {
        val nonExistentFile = File(tempDir, "non-existent.txt")
        val key = "test-key"

        val result = s3Client.putObject(key, nonExistentFile)
        result.printToConsole()

        assertThat(result).isInstanceOf(Result.Failure::class.java)
        val failure = result as Result.Failure

        assertThat(failure.throwable).isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `putObject - handles empty file correctly`() = runTest {
        val emptyFile = File(tempDir, "empty.txt").apply {
            writeText("")
        }
        val key = "empty-folder/empty-file.txt"

        val result = s3Client.putObject(key, emptyFile)
        result.printToConsole()

        assertThat(result).isInstanceOf(Result.Success::class.java)
        val success = result as Result.Success

        assertThat(success.value.toString()).isEqualTo("${config.endpointUrl}/$key")
    }

    @Test
    fun `putObject - handles nested key structure`() = runTest {
        val key = "level1/level2/level3/deep-file.txt"

        val result = s3Client.putObject(key, testFile)
        result.printToConsole()

        assertThat(result).isInstanceOf(Result.Success::class.java)
        val success = result as Result.Success

        assertThat(success.value.toString()).isEqualTo("${config.endpointUrl}/$key")
    }

    @Test
    fun `putObject - returns encoded URL when key contains characters illegal in URI`() = runTest {
        // brackets and spaces are legal in S3 keys and come from parameterized test names
        val key = "prefix/TestClass_method[api22] param.txt"

        val result = s3Client.putObject(key, testFile)
        result.printToConsole()

        assertThat(result).isInstanceOf(Result.Success::class.java)
        val success = result as Result.Success

        assertThat(success.value.toString())
            .isEqualTo("${config.endpointUrl}/prefix/TestClass_method%5Bapi22%5D%20param.txt")
    }

    @Test
    fun `putObject - calls OperationsListener onOperationSuccess when upload succeeds`() = runTest {
        val key = "test-key"

        val result = s3Client.putObject(key, testFile)

        assertThat(result).isInstanceOf(Result.Success::class.java)
        verify(mockOperationsListener).onOperationSuccess(
            operationName = eq("put"),
            duration = any()
        )
    }

    @Test
    fun `putObject - calls OperationsListener onOperationFailure when upload fails`() = runTest {
        val nonExistentFile = File(tempDir, "non-existent.txt")
        val key = "test-key"

        val result = s3Client.putObject(key, nonExistentFile)

        assertThat(result).isInstanceOf(Result.Failure::class.java)
        verify(mockOperationsListener).onOperationFailure(
            throwable = isA<IllegalArgumentException>(),
            operationName = eq("put"),
            duration = any()
        )
    }

    @Test
    fun `putObject - works without OperationsListener`() = runTest {
        val mockAwsS3Client = mock<AWS_S3Client>()
        whenever(mockAwsS3Client.putObject(any())).thenReturn(PutObjectResponse {})
        val s3ClientWithoutListener = S3ClientImpl(config.endpointUrl, mockAwsS3Client, null)
        val key = "test-key"

        val result = s3ClientWithoutListener.putObject(key, testFile)

        assertThat(result).isInstanceOf(Result.Success::class.java)
        val success = result as Result.Success
        assertThat(success.value.toString()).isEqualTo("${config.endpointUrl}/$key")
    }

    @Test
    fun `deleteObject - deletes the exact key and reports success`() = runTest {
        val requests = mutableListOf<String>()
        val client = startServer { exchange ->
            requests.add("${exchange.requestMethod} ${exchange.requestURI.path}")
            exchange.use { it.sendResponseHeaders(204, -1) }
        }

        client.deleteObject("job/nested/a + %2F.apk").getOrThrow()

        assertThat(requests).containsExactly("DELETE /bucket/job/nested/a + %2F.apk")
        verify(mockOperationsListener).onOperationSuccess(eq("delete"), any())
    }

    @Test
    fun `deleteObject - reports storage errors to the caller and listener`() = runTest {
        val client = startServer { it.reply(403, "<Error><Code>AccessDenied</Code></Error>".toByteArray()) }

        val result = client.deleteObject("job/denied")

        assertThat(result).isInstanceOf(Result.Failure::class.java)
        val failure = (result as Result.Failure).throwable as S3Exception
        assertThat(failure.sdkErrorMetadata.errorCode).isEqualTo("AccessDenied")
        verify(mockOperationsListener).onOperationFailure(eq(failure), eq("delete"), any())
    }

    @Test
    fun `listObject - returns relative keys from all pages when using a prefix client`() = runTest {
        val requests = mutableListOf<String>()
        val bytes = byteArrayOf(0, 127, -1, 10)
        val client = startServer { exchange ->
            val query = exchange.requestURI.rawQuery
            if (query != null && "list-type=2" in query) {
                val decoded = URLDecoder.decode(query, "UTF-8")
                requests.add(decoded)
                val last = "continuation-token=token/2" in decoded
                val key = if (last) "b" else "a file"
                val token = if (last) "" else "<NextContinuationToken>token/2</NextContinuationToken>"
                val xml = "<ListBucketResult><IsTruncated>${!last}</IsTruncated>$token" +
                    "<Contents><Key>prod/job/$key</Key></Contents></ListBucketResult>"
                exchange.reply(200, xml.toByteArray())
            } else if (exchange.requestMethod == "DELETE") {
                requests.add("DELETE ${exchange.requestURI.path}")
                exchange.use { it.sendResponseHeaders(204, -1) }
            } else {
                requests.add(exchange.requestURI.path)
                exchange.reply(200, bytes)
            }
        }

        val scoped = S3PrefixClient(client, "prod")
        val keys = scoped.listObjects("job/").getOrThrow()
        assertThat(keys).containsExactly("job/a file", "job/b").inOrder()
        val target = tempDir.resolve("download").apply { writeText("old") }
        scoped.getObject(keys.first(), target).getOrThrow()
        assertThat(target.readBytes()).isEqualTo(bytes)
        scoped.deleteObject(keys.first()).getOrThrow()
        assertThat(requests).hasSize(4)
        assertThat(requests[0]).contains("prefix=prod/job/")
        assertThat(requests[1]).contains("prefix=prod/job/")
        assertThat(requests[2]).isEqualTo("/bucket/prod/job/a file")
        assertThat(requests[3]).isEqualTo("DELETE /bucket/prod/job/a file")
        verify(mockOperationsListener).onOperationSuccess(eq("list"), any())
        verify(mockOperationsListener).onOperationSuccess(eq("get"), any())
    }

    @Test
    fun `listObject - returns an empty list when no keys match the prefix`() = runTest {
        val client = startServer { it.reply(200, "<ListBucketResult/>".toByteArray()) }
        assertThat(client.listObjects("absent/").getOrThrow()).isEmpty()
    }

    @Test
    fun `getObject - replaces the destination with an empty file when Content-Length is zero`() = runTest {
        val client = startServer { exchange ->
            exchange.use {
                it.responseHeaders.set("Content-Length", "0")
                it.sendResponseHeaders(200, -1)
            }
        }
        val target = tempDir.resolve("empty").apply { writeText("old") }
        client.getObject("empty", target).getOrThrow()
        assertThat(target.readBytes()).isEmpty()
    }

    @Test
    fun `getObject - replaces the destination with an empty file when the chunked response is empty`() = runTest {
        val client = startServer { it.reply(200, byteArrayOf()) }
        val target = tempDir.resolve("empty").apply { writeText("old") }
        client.getObject("empty", target).getOrThrow()
        assertThat(target.readBytes()).isEmpty()
    }

    @Test
    fun `listObject - returns Failure when a truncated page has no continuation token`() = runTest {
        val client = startServer {
            it.reply(200, "<ListBucketResult><IsTruncated>true</IsTruncated></ListBucketResult>".toByteArray())
        }
        assertThat(client.listObjects("job/")).isInstanceOf(Result.Failure::class.java)
    }

    @Test
    fun `listObject - returns Failure when a later page cannot be fetched`() = runTest {
        val client = startServer { exchange ->
            if ("continuation-token" in exchange.requestURI.rawQuery) {
                exchange.reply(403, "<Error><Code>AccessDenied</Code></Error>".toByteArray())
            } else {
                exchange.reply(
                    200, ("<ListBucketResult><IsTruncated>true</IsTruncated>" +
                        "<Contents><Key>first</Key></Contents><NextContinuationToken>2</NextContinuationToken>" +
                        "</ListBucketResult>").toByteArray()
                )
            }
        }
        assertThat(client.listObjects("")).isInstanceOf(Result.Failure::class.java)
        verify(mockOperationsListener).onOperationFailure(any(), eq("list"), any())
    }

    @Test
    fun `getObject - preserves the destination and removes the temporary file when the download is interrupted`() =
        runTest {
            val client = startServer { exchange ->
                exchange.use {
                    it.sendResponseHeaders(200, 100)
                    it.responseBody.write(1)
                }
            }
            val target = tempDir.resolve("download").apply { writeText("original") }
            assertThat(client.getObject("incomplete", target)).isInstanceOf(Result.Failure::class.java)
            assertThat(target.readText()).isEqualTo("original")
            assertThat(tempDir.listFiles()!!.toList()).containsExactly(target)
            verify(mockOperationsListener).onOperationFailure(any(), eq("get"), any())
        }

    private fun startServer(handler: HttpHandler): S3Client {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        httpServer = server
        server.createContext("/", handler)
        server.start()
        return S3Client.create(
            S3ClientConfig(
                endpointUrl = URI("http://127.0.0.1:${server.address.port}/bucket").toURL(),
                accessKeyId = "test",
                secretAccessKey = "test",
                httpClientConfig = S3ClientConfig.HttpClientConfig(),
            ),
            mockOperationsListener,
        )
    }

    private fun HttpExchange.reply(code: Int, body: ByteArray) {
        use {
            sendResponseHeaders(code, body.size.toLong())
            responseBody.write(body)
        }
    }

    private fun Result<URL>.printToConsole() {
        when (this) {
            is Result.Success -> println("SUCCESS: ${this.value}")
            is Result.Failure -> {
                println("FAILURE: ${this.throwable.javaClass.simpleName}: ${this.throwable.message}")
                this.throwable.printStackTrace()
            }
        }
    }
}
