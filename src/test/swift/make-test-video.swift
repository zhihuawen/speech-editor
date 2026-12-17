// Writes src/test/resources/three-pages.mov, the screen recording PagesHelperTest reads.
//
// Usage: swiftc -o build/make-test-video src/test/swift/make-test-video.swift
//        build/make-test-video src/test/resources/three-pages.mov
//
// Three pages of large text, stored the way macOS screen recordings store them: a frame only when
// the picture changes. Page one sits still; page two has a mouse pointer wandering over it; between
// pages the text slides off to the left over a quarter of a second. After page three, a page turn
// is started and abandoned, which must not count as a fourth page.

import AVFoundation
import AppKit

let width = 600, height = 800
let pages = [
    ["The first page", "starts the story", "of a small fox"],
    ["The second page", "has a pointer", "moving over it"],
    ["The third page", "ends the story", "of the small fox"],
]

let out = URL(fileURLWithPath: CommandLine.arguments[1])
try? FileManager.default.removeItem(at: out)
let writer = try AVAssetWriter(outputURL: out, fileType: .mov)
let input = AVAssetWriterInput(mediaType: .video, outputSettings: [
    AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: width, AVVideoHeightKey: height,
])
let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: [
    kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
    kCVPixelBufferWidthKey as String: width, kCVPixelBufferHeightKey as String: height,
])
writer.add(input)
writer.startWriting()
writer.startSession(atSourceTime: .zero)

/** Writes one frame shown from {@code seconds} on: page {@code page} shifted left by {@code shift} px. */
func frame(_ seconds: Double, page: Int, shift: CGFloat = 0, pointer: CGPoint? = nil) {
    var buffer: CVPixelBuffer?
    CVPixelBufferPoolCreatePixelBuffer(nil, adaptor.pixelBufferPool!, &buffer)
    let pb = buffer!
    CVPixelBufferLockBaseAddress(pb, [])
    let ctx = CGContext(data: CVPixelBufferGetBaseAddress(pb), width: width, height: height,
                        bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(pb),
                        space: CGColorSpaceCreateDeviceRGB(),
                        bitmapInfo: CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.noneSkipFirst.rawValue)!
    ctx.setFillColor(.white)
    ctx.fill(CGRect(x: 0, y: 0, width: width, height: height))
    NSGraphicsContext.current = NSGraphicsContext(cgContext: ctx, flipped: false)
    let attrs: [NSAttributedString.Key: Any] = [.font: NSFont.systemFont(ofSize: 44), .foregroundColor: NSColor.black]
    for (i, line) in pages[page].enumerated() {
        (line as NSString).draw(at: CGPoint(x: 50 - shift, y: CGFloat(height - 150 - i * 90)), withAttributes: attrs)
    }
    if let p = pointer { // a pointer-sized dark arrow head
        ctx.setFillColor(.black)
        ctx.move(to: p)
        ctx.addLine(to: CGPoint(x: p.x, y: p.y - 22))
        ctx.addLine(to: CGPoint(x: p.x + 14, y: p.y - 16))
        ctx.fillPath()
    }
    NSGraphicsContext.current = nil
    CVPixelBufferUnlockBaseAddress(pb, [])
    while !input.isReadyForMoreMediaData { usleep(1000) }
    adaptor.append(pb, withPresentationTime: CMTime(seconds: seconds, preferredTimescale: 600))
}

/** Page {@code from} slides away over 0.25 s, leaving page {@code to}. */
func turn(at start: Double, from: Int, to: Int) {
    for step in 1...5 {
        frame(start + Double(step) * 0.05, page: from, shift: CGFloat(step) * 120)
    }
    frame(start + 0.3, page: to)
}

frame(0, page: 0)
turn(at: 1.5, from: 0, to: 1)
for step in 0..<15 { // the pointer wanders over page two for 1.5 s
    frame(2.0 + Double(step) * 0.1, page: 1, pointer: CGPoint(x: 120 + step * 20, y: 300 + (step % 3) * 15))
}
turn(at: 4.0, from: 1, to: 2)
frame(5.5, page: 2, shift: 120) // a page turn started and abandoned
frame(5.55, page: 2)
frame(7.0, page: 2) // the recording ends a while later

input.markAsFinished()
let done = DispatchSemaphore(value: 0)
writer.finishWriting { done.signal() }
done.wait()
if writer.status != .completed { fatalError("writing failed: \(String(describing: writer.error))") }
