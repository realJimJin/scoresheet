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
      val workflow = Benchmark.run(ApprovalWorkflow.fixtures,ApprovalWorkflow.strategies,new Telemetry(sdk))
      val allResults = results ++ workflow
      val exported = spans.getFinishedSpanItems.asScala.toVector
      assertEquals(exported.size, allResults.size * 4)
      val evaluations = exported.filter(_.getName == "scoresheet.evaluate")
      val children = exported.filterNot(_.getName == "scoresheet.evaluate")
      assertEquals(evaluations.size,allResults.size)
      assertEquals(children.map(_.getName).toSet, Set("scoresheet.prepare","scoresheet.query","scoresheet.verify"))
      assert(children.forall(s => evaluations.exists(_.getSpanId == s.getParentSpanId)))
      assert(evaluations.forall(_.getAttributes.get(AttributeKey.booleanKey("scoresheet.correct")) != null))
      assert(evaluations.exists(s => !s.getAttributes.get(AttributeKey.booleanKey("scoresheet.correct"))))
      val outcomes = evaluations.map(_.getAttributes.get(AttributeKey.stringKey("scoresheet.outcome"))).toSet
      assert(outcomes.contains("abstained"))
      assert(outcomes.contains("false-positive"))
      assert(outcomes.contains("correct"))
      assert(exported.forall(s => !s.getAttributes.toString.contains("g1f3") && !s.getAttributes.toString.contains("request-removal")))
      val names = reader.collectAllMetrics().asScala.map(_.getName).toSet
      assert(names.contains("scoresheet.query.duration"))
      assert(names.contains("scoresheet.retained.size"))
      assert(names.contains("scoresheet.result.count"))
    finally sdk.close()
  }
  test("OTLP is opt-in and requires an explicit collector") {
    assert(Telemetry.open("otlp",None).isLeft)
  }
