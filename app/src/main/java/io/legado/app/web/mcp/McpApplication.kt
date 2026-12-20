package io.legado.app.web.mcp

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.RoutingContext
import io.legado.app.api.controller.BookSourceController
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.mcpStreamableHttp

private const val MAX_MCP_REQUEST_BODY_BYTES = 2L * 1024L * 1024L

fun Application.configureMcp(
    tokenRequiredProvider: () -> Boolean,
    tokenProvider: () -> String?,
    unauthorizedMessage: () -> String,
    allowedHosts: List<String>,
    allowedOrigins: List<String>,
    serverFactory: RoutingContext.() -> Server,
) {
    intercept(ApplicationCallPipeline.Plugins) {
        context.response.header(HttpHeaders.CacheControl, "no-store")
        if (!context.request.header(HttpHeaders.TransferEncoding).isNullOrBlank()) {
            context.respondText(
                text = "Chunked transfer encoding is not supported",
                status = HttpStatusCode.LengthRequired,
            )
            finish()
            return@intercept
        }
        if (
            tokenRequiredProvider() &&
            !BookSourceController.matchesJsSourceApiToken(
                tokenProvider(),
                context.request.header(McpAccess.TOKEN_HEADER),
            )
        ) {
            context.respondText(
                text = unauthorizedMessage(),
                status = HttpStatusCode.Unauthorized,
            )
            finish()
            return@intercept
        }
        val rawContentLength = context.request.header(HttpHeaders.ContentLength)
        if (rawContentLength != null) {
            val contentLength = rawContentLength.trim().toLongOrNull()
            if (contentLength == null) {
                context.respondText(
                    text = "Invalid Content-Length header",
                    status = HttpStatusCode.BadRequest,
                )
                finish()
                return@intercept
            }
            if (contentLength < 0 || contentLength > MAX_MCP_REQUEST_BODY_BYTES) {
                context.respondText(
                    text = "Request body too large",
                    status = HttpStatusCode.PayloadTooLarge,
                )
                finish()
                return@intercept
            }
        } else if (context.request.httpMethod == HttpMethod.Post) {
            context.respondText(
                text = "Content-Length header is required",
                status = HttpStatusCode.LengthRequired,
            )
            finish()
            return@intercept
        }
    }
    mcpStreamableHttp(
        path = McpAccess.PATH,
        allowedHosts = allowedHosts,
        allowedOrigins = allowedOrigins,
        block = serverFactory,
    )
}
