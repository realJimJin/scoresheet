// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.api.common.{AttributeKey, Attributes}
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.`export`.SimpleSpanProcessor
import io.opentelemetry.sdk.metrics.SdkMeterProvider
import io.opentelemetry.sdk.metrics.`export`.PeriodicMetricReader
import io.opentelemetry.exporter.logging.{LoggingMetricExporter, LoggingSpanExporter}
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter
import io.opentelemetry.exporter.otlp.http.metrics.OtlpHttpMetricExporter
import java.time.Duration

/** Observe measurements, never persist or export raw event histories. */
final class Telemetry(otel: OpenTelemetry) extends Observer:
  private val tracer = otel.getTracer("scoresheet", "0.1.0")
  private val meter = otel.getMeter("scoresheet")
  private val duration = meter.histogramBuilder("scoresheet.query.duration").setUnit("s").build()
  private val resultCount = meter.counterBuilder("scoresheet.result.count").build()
  private val bytes = meter.histogramBuilder("scoresheet.retained.size").setUnit("By").build()

  override def stage[A](name: String)(run: => A): A =
    val span = tracer.spanBuilder(s"scoresheet.$name").startSpan()
    val scope = span.makeCurrent()
    try run
    catch
      case e: Exception =>
        span.setStatus(io.opentelemetry.api.trace.StatusCode.ERROR)
        throw e
    finally
      scope.close()
      span.end()

  def measure(strategy: String, fixture: Fixture)(run: => Result): Result =
    val span = tracer.spanBuilder("scoresheet.evaluate")
      .setAttribute("scoresheet.strategy", strategy)
      .setAttribute("scoresheet.fixture", fixture.id)
      .setAttribute("scoresheet.pair", fixture.pair)
      .startSpan()
    val scope = span.makeCurrent()
    try
      val result = run
      val labels = Attributes.of(AttributeKey.stringKey("scoresheet.strategy"), strategy)
      val outcomes = labels.toBuilder.put("scoresheet.correct", result.correct).put("scoresheet.outcome", result.outcome).build()
      span.setAttribute("scoresheet.correct", result.correct)
      span.setAttribute("scoresheet.outcome", result.outcome)
      span.setAttribute("scoresheet.retained.bytes", result.retainedBytes.toLong)
      span.setAttribute("scoresheet.prepare.ns", result.prepareNs)
      span.setAttribute("scoresheet.query.ns", result.queryNs)
      duration.record(result.queryNs.toDouble / 1e9, labels)
      bytes.record(result.retainedBytes.toDouble, labels)
      resultCount.add(1L, outcomes)
      result
    catch
      case e: Exception =>
        span.recordException(e)
        span.setStatus(io.opentelemetry.api.trace.StatusCode.ERROR)
        throw e
    finally
      scope.close()
      span.end()

object Telemetry:
  final case class Session(observer: Observer, close: () => Unit)
  def open(mode: String, endpoint: Option[String]): Either[String, Session] =
    if mode == "off" then Right(Session(Observer.silent, () => ()))
    else if mode != "console" && mode != "otlp" then Left("Unknown telemetry mode")
    else if mode == "otlp" && endpoint.isEmpty then Left("OTLP requires --endpoint=http://localhost:4318 or an explicit trusted collector")
    else
      try
        val traceExporter = if mode == "console" then LoggingSpanExporter.create()
          else OtlpHttpSpanExporter.builder().setEndpoint(endpoint.get.stripSuffix("/") + "/v1/traces").build()
        val metricExporter = if mode == "console" then LoggingMetricExporter.create()
          else OtlpHttpMetricExporter.builder().setEndpoint(endpoint.get.stripSuffix("/") + "/v1/metrics").build()
        val traces = SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(traceExporter)).build()
        val metrics = SdkMeterProvider.builder()
          .registerMetricReader(PeriodicMetricReader.builder(metricExporter).setInterval(Duration.ofSeconds(10)).build()).build()
        val sdk = OpenTelemetrySdk.builder().setTracerProvider(traces).setMeterProvider(metrics).build()
        Right(Session(new Telemetry(sdk), () => sdk.close()))
      catch case e: Exception => Left(e.getMessage)
