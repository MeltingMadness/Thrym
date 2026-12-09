import XCTest
@testable import ThrymIOS

/// The y axis of „Volumen über acht Wochen“: no axis without volume, whole and distinct labels.
final class VolumeChartAxisTests: XCTestCase {

    func testNoVolumeGivesNoAxis() {
        XCTAssertNil(ILVolumeChartAxis.forValues([]))
        XCTAssertNil(ILVolumeChartAxis.forValues(Array(repeating: 0, count: 8)))
        XCTAssertNil(ILVolumeChartAxis.forValues([0, .nan, -0.0]))
    }

    func testSmallVolumesGetWholeStepsOfAtLeastOne() {
        XCTAssertEqual(ILVolumeChartAxis.forValues([0, 0.4]), ILVolumeChartAxis(max: 1, step: 1))
        XCTAssertEqual(ILVolumeChartAxis.forValues([0, 2.5, 3]), ILVolumeChartAxis(max: 3, step: 1))
        XCTAssertEqual(ILVolumeChartAxis.forValues([7]), ILVolumeChartAxis(max: 8, step: 2))
    }

    func testLargeVolumesGetRoundSteps() {
        XCTAssertEqual(ILVolumeChartAxis.forValues([0, 12_000, 8_500]), ILVolumeChartAxis(max: 15_000, step: 5_000))
        XCTAssertEqual(ILVolumeChartAxis.forValues([4_000]), ILVolumeChartAxis(max: 4_000, step: 1_000))
        XCTAssertEqual(ILVolumeChartAxis.forValues([26_431.5]), ILVolumeChartAxis(max: 30_000, step: 10_000))
    }

    func testLabelsWithoutDecimalsNeverRepeat() throws {
        for top in [0.1, 0.9, 1, 1.5, 3.3, 4.2, 9.99, 17, 99, 101, 2_345.6, 87_654, 1_234_567] {
            let axis = try XCTUnwrap(ILVolumeChartAxis.forValues([0, top]))
            XCTAssertGreaterThanOrEqual(axis.step, 1, "step of \(top)")
            XCTAssertEqual(axis.step.rounded(), axis.step, "step of \(top)")
            XCTAssertGreaterThanOrEqual(axis.max, top, "top of \(top)")
            let labels = axis.ticks.map { $0.formatted(.number.precision(.fractionLength(0...0))) }
            XCTAssertEqual(Set(labels).count, labels.count, "labels of \(top): \(labels)")
            XCTAssertTrue((2...7).contains(labels.count), "labels of \(top): \(labels)")
        }
    }
}
