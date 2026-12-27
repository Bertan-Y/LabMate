import XCTest
@testable import LabMateCore

final class LabToolsTests: XCTestCase {

    // MARK: - LabMathEngine: Molarite

    func testCalculateMolarityMass_NaClOneMolarHalfLiter() throws {
        // 1.0 M NaCl (MW = 58.44 g/mol) in 500 mL -> 29.22 g
        let result = try LabMathEngine.calculateMolarityMass(
            molarityM: 1.0,
            volumeMl: 500.0,
            molecularWeight: 58.44
        )
        XCTAssertEqual(result.value, 29.22, accuracy: 1e-6)
        XCTAssertEqual(result.unit, "g")
        XCTAssertTrue(result.formatted.contains("29.22"))
    }

    func testCalculateMolarity_FromMassAndVolume() throws {
        // 58.44 g NaCl in 1000 mL -> 1.0 M
        let result = try LabMathEngine.calculateMolarity(
            massGrams: 58.44,
            volumeMl: 1000.0,
            molecularWeight: 58.44
        )
        XCTAssertEqual(result.value, 1.0, accuracy: 1e-6)
        XCTAssertEqual(result.unit, "M")
    }

    func testCalculateMolarityMass_InvalidMolecularWeightThrows() {
        XCTAssertThrowsError(
            try LabMathEngine.calculateMolarityMass(molarityM: 1.0, volumeMl: 100.0, molecularWeight: 0.0)
        ) { error in
            guard case LabMathError.invalidInput = error else {
                return XCTFail("Expected LabMathError.invalidInput, got \(error)")
            }
        }
    }

    // MARK: - LabMathEngine: Dilüsyon (C1*V1 = C2*V2)

    func testCalculateDilution_SolveV1() throws {
        // C1 = 10 M, C2 = 0.5 M, V2 = 100 mL -> V1 = 5 mL
        let result = try LabMathEngine.calculateDilution(c1: 10.0, v1: nil, c2: 0.5, v2: 100.0)
        XCTAssertEqual(result.value, 5.0, accuracy: 1e-6)
        XCTAssertEqual(result.unit, "mL")
    }

    func testCalculateDilution_SolveC2() throws {
        // C1 = 2 M, V1 = 25 mL, V2 = 100 mL -> C2 = 0.5 M
        let result = try LabMathEngine.calculateDilution(c1: 2.0, v1: 25.0, c2: nil, v2: 100.0)
        XCTAssertEqual(result.value, 0.5, accuracy: 1e-6)
        XCTAssertEqual(result.unit, "M")
    }

    func testCalculateDilution_WrongUnknownCountThrows() {
        XCTAssertThrowsError(
            try LabMathEngine.calculateDilution(c1: 1.0, v1: nil, c2: nil, v2: 100.0)
        ) { error in
            guard case LabMathError.invalidInput = error else {
                return XCTFail("Expected invalidInput, got \(error)")
            }
        }
    }

    // MARK: - LabMathEngine: Seri Dilüsyon

    func testCalculateSerialDilution_TwoFoldFourSteps() throws {
        let steps = try LabMathEngine.calculateSerialDilution(
            initialConcentration: 100.0,
            concentrationUnit: "µM",
            dilutionFactor: 2.0,
            steps: 4,
            finalVolumePerTubeMl: 1.0
        )
        XCTAssertEqual(steps.count, 4)
        XCTAssertEqual(steps[0].concentration, 50.0, accuracy: 1e-6)
        XCTAssertEqual(steps[1].concentration, 25.0, accuracy: 1e-6)
        XCTAssertEqual(steps[2].concentration, 12.5, accuracy: 1e-6)
        XCTAssertEqual(steps[3].concentration, 6.25, accuracy: 1e-6)
        XCTAssertEqual(steps[3].cumulativeFactor, 16.0, accuracy: 1e-6)
        XCTAssertEqual(steps[0].transferVolumeMl, 0.5, accuracy: 1e-6)
        XCTAssertEqual(steps[0].diluentVolumeMl, 0.5, accuracy: 1e-6)
    }

    // MARK: - LabMathEngine: Yüzde Çözelti

    func testCalculatePercentWV_AndVV() throws {
        let wv = try LabMathEngine.calculatePercentWV(percent: 5.0, totalVolumeMl: 200.0)
        XCTAssertEqual(wv.soluteAmount, 10.0, accuracy: 1e-6)
        XCTAssertEqual(wv.soluteUnit, "g")
        XCTAssertNil(wv.solventVolumeMl)

        let vv = try LabMathEngine.calculatePercentVV(percent: 70.0, totalVolumeMl: 500.0)
        XCTAssertEqual(vv.soluteAmount, 350.0, accuracy: 1e-6)
        XCTAssertEqual(vv.solventVolumeMl ?? -1, 150.0, accuracy: 1e-6)
    }

    // MARK: - LabMathEngine: Birim Dönüştürücü

    func testConvertUnit_MolarityVolumeMass() throws {
        let mToMicro = try LabMathEngine.convertUnit(value: 1.5, from: .mM, to: .uM)
        XCTAssertEqual(mToMicro.value, 1500.0, accuracy: 1e-6)

        let mlToUl = try LabMathEngine.convertUnit(value: 0.25, from: "mL", to: "µL")
        XCTAssertEqual(mlToUl.value, 250.0, accuracy: 1e-6)

        let mgToUg = try LabMathEngine.convertUnit(value: 2.0, from: .mg, to: .ug)
        XCTAssertEqual(mgToUg.value, 2000.0, accuracy: 1e-6)
    }

    func testConvertUnit_IncompatibleDimensionsThrows() {
        XCTAssertThrowsError(
            try LabMathEngine.convertUnit(value: 10.0, from: .mL, to: .mg)
        ) { error in
            guard case LabMathError.incompatibleUnits = error else {
                return XCTFail("Expected incompatibleUnits, got \(error)")
            }
        }
    }

    // MARK: - QRProtocolShare Round-Trip

    func testQRProtocolShare_EncodeDecodeRoundTrip() throws {
        let original = Procedure(
            id: "proc-qr-001",
            ad: "PCR Amplifikasyon",
            malzemeler: [
                Ingredient(isim: "Taq Polimeraz", miktar: "0.5", birim: "µL"),
                Ingredient(isim: "dNTP Mix", miktar: "2", birim: "µL")
            ],
            beklemeler: [
                TimerStep(id: "t-1", label: "İlk Denatürasyon", durationSeconds: 180)
            ],
            adimlar: "Karışımı buz üzerinde hazırlayın.",
            protocolSteps: [
                ProcedureStep(type: "ACTION", action: "Master mix hazırla", durationSeconds: 0, description: "Buz üzerinde karıştır"),
                ProcedureStep(type: "WAIT", action: "Denatürasyon", durationSeconds: 180, description: "95°C 3 dk")
            ]
        )

        let encoded = try QRProtocolShare.encode(original)
        XCTAssertTrue(QRProtocolShare.isProtocolPayload(encoded))

        let decoded = try QRProtocolShare.decode(encoded)
        XCTAssertEqual(decoded.id, original.id)
        XCTAssertEqual(decoded.ad, original.ad)
        XCTAssertEqual(decoded.malzemeler.count, 2)
        XCTAssertEqual(decoded.malzemeler[0].isim, "Taq Polimeraz")
        XCTAssertEqual(decoded.beklemeler.count, 1)
        XCTAssertEqual(decoded.beklemeler[0].durationSeconds, 180)
        XCTAssertEqual(decoded.protocolSteps.count, 2)
        XCTAssertEqual(decoded.protocolSteps[1].type, "WAIT")
    }

    func testQRProtocolShare_InvalidPayloadThrows() {
        XCTAssertFalse(QRProtocolShare.isProtocolPayload("RANDOM_BARCODE_1234"))
        XCTAssertThrowsError(try QRProtocolShare.decode("RANDOM_BARCODE_1234")) { error in
            XCTAssertEqual(error as? QRProtocolShareError, .invalidPrefix)
        }
    }
}
