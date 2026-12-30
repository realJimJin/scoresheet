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
      val expectedByCase = allResults.map(r => (r.strategy,r.id,r.pair) -> r).toMap
      assertEquals(expectedByCase.size,allResults.size)
      val exportedCases = evaluations.map { span =>
        val attrs = span.getAttributes
        val key = (
          attrs.get(AttributeKey.stringKey("scoresheet.strategy")),
          attrs.get(AttributeKey.stringKey("scoresheet.fixture")),
          attrs.get(AttributeKey.stringKey("scoresheet.pair"))
        )
        val result = expectedByCase.getOrElse(key,fail(s"Unexpected evaluation span: $key"))
        assertEquals(attrs.get(AttributeKey.stringKey("scoresheet.outcome")),result.outcome,s"case $key")
        assertEquals(attrs.get(AttributeKey.booleanKey("scoresheet.correct")),java.lang.Boolean.valueOf(result.correct),s"case $key")
        key
      }
      assertEquals(exportedCases.toSet,expectedByCase.keySet)
      assertEquals(exportedCases.distinct.size,evaluations.size)
      assertEquals(allResults.map(_.outcome).toSet,Set("correct","false-positive","false-negative","abstained"))
      assert(exported.forall(s => !s.getAttributes.toString.contains("g1f3") && !s.getAttributes.toString.contains("request-removal")))
      val collected = reader.collectAllMetrics().asScala.toVector
      val names = collected.map(_.getName).toSet
      assert(names.contains("scoresheet.query.duration"))
      assert(names.contains("scoresheet.retained.size"))
      assert(names.contains("scoresheet.result.count"))
      val expectedCounts = allResults.groupMapReduce(r => (r.strategy,r.outcome,java.lang.Boolean.valueOf(r.correct)))(_ => 1L)(_ + _)
      val points = collected.find(_.getName == "scoresheet.result.count").get.getLongSumData.getPoints.asScala.toVector
      val actualCounts = points.map { point =>
        val attrs = point.getAttributes
        val key = (
          attrs.get(AttributeKey.stringKey("scoresheet.strategy")),
          attrs.get(AttributeKey.stringKey("scoresheet.outcome")),
          attrs.get(AttributeKey.booleanKey("scoresheet.correct"))
        )
        key -> point.getValue
      }.toMap
      assertEquals(actualCounts.size,points.size)
      assertEquals(actualCounts,expectedCounts)
    finally sdk.close()
  }
  test("OTLP is opt-in and requires an explicit collector") {
    assert(Telemetry.open("otlp",None).isLeft)
  }
