// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.`export`.SimpleSpanProcessor
import io.opentelemetry.sdk.metrics.SdkMeterProvider
import scala.jdk.CollectionConverters.*

class TelemetryTest extends munit.FunSuite:
  test("real OTel spans and metrics contain correctness, not move history") {
    val spans = InMemorySpanExporter.create()
    val reader = InMemoryMetricReader.create()
    val traces = SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(spans)).build()
    val metrics = SdkMeterProvider.builder().registerMetricReader(reader).build()
    val sdk = OpenTelemetrySdk.builder().setTracerProvider(traces).setMeterProvider(metrics).build()
    try
      val results = Benchmark.run(Fixtures.all,Strategy.all,new Telemetry(sdk))
      val exported = spans.getFinishedSpanItems.asScala.toVector
      assertEquals(exported.size, results.size * 4)
      val evaluations = exported.filter(_.getName == "scoresheet.evaluate")
      val children = exported.filterNot(_.getName == "scoresheet.evaluate")
      assertEquals(evaluations.size,results.size)
      assertEquals(children.map(_.getName).toSet, Set("scoresheet.prepare","scoresheet.query","scoresheet.verify"))
      assert(children.forall(s => evaluations.exists(_.getSpanId == s.getParentSpanId)))
      assert(evaluations.forall(_.getAttributes.get(AttributeKey.booleanKey("scoresheet.correct")) != null))
      assert(evaluations.exists(s => !s.getAttributes.get(AttributeKey.booleanKey("scoresheet.correct"))))
      assert(exported.forall(!_.getAttributes.toString.contains("g1f3")))
      val names = reader.collectAllMetrics().asScala.map(_.getName).toSet
      assert(names.contains("scoresheet.query.duration"))
      assert(names.contains("scoresheet.retained.size"))
      assert(names.contains("scoresheet.result.count"))
    finally sdk.close()
  }
  test("OTLP is opt-in and requires an explicit collector") {
    assert(Telemetry.open("otlp",None).isLeft)
  }
