// Page finder for Screen Speaker: splits a screen recording of an ebook into its pages.
//
// Usage: pages <video-file> <output-dir>
// Decodes the video and watches a small grayscale thumbnail of it ten times a second. A page is a
// picture that stays still for a moment (STABLE_SECONDS); page-turn animations and scrolling never
// do, and a mouse pointer moving over the page changes too few pixels to count. Screen recordings
// store a frame only when the screen changes, so a still page is mostly a gap between two frames.
// Each new page is written to <output-dir> as a full-size PNG once it has been still long enough,
// and announced on stdout:
//
//   page <seconds> <png-path>      a new page, first seen still at <seconds> into the video
//   progress <seconds> <duration>  how far decoding has got, about once a second of video
//
// A settled picture that matches the page before it (the pointer wandered, or a turn was started
// and abandoned) is not a new page. Exit status 1 with a message on stderr if the video cannot be
// read.
//
// Built by Gradle (`swiftc -O -o build/helpers/bin/pages src/main/swift/pages.swift`) and bundled in
// the jar as /bin/pages. Uses AVFoundation, so this is macOS only.

import AVFoundation
import CoreVideo
import Foundation
import ImageIO
import UniformTypeIdentifiers

/** Time between two thumbnails compared. */
let SAMPLE_SECONDS = 0.1
/** How long a picture must stay still to count as a page. */
let STABLE_SECONDS = 0.4
/** Thumbnail width in pixels; the height follows the video's shape. */
let THUMB_WIDTH = 160
/** A thumbnail pixel has changed when its gray level moves by more than this (0-255). */
let PIXEL_DELTA = 24
/** Two thumbnails show different pictures when more than this share of their pixels changed. */
let CHANGED_SHARE = 0.01

func fail(_ message: String) -> Never {
    FileHandle.standardError.write((message + "\n").data(using: .utf8)!)
    exit(1)
}

func tell(_ line: String) {
    print(line)
    fflush(stdout) // stdout is a pipe, so it would otherwise be block-buffered
}

struct Thumb {
    let pixels: [UInt8]
}

/** Share of pixels whose gray level differs by more than PIXEL_DELTA. */
func changedShare(_ a: Thumb, _ b: Thumb) -> Double {
    var changed = 0
    for i in 0..<a.pixels.count where abs(Int(a.pixels[i]) - Int(b.pixels[i])) > PIXEL_DELTA {
        changed += 1
    }
    return Double(changed) / Double(a.pixels.count)
}

/** A THUMB_WIDTH-wide gray thumbnail of a BGRA frame: each thumbnail pixel averages its cell. */
func thumbnail(_ buffer: CVPixelBuffer) -> Thumb {
    CVPixelBufferLockBaseAddress(buffer, .readOnly)
    defer { CVPixelBufferUnlockBaseAddress(buffer, .readOnly) }
    let width = CVPixelBufferGetWidth(buffer), height = CVPixelBufferGetHeight(buffer)
    let rowBytes = CVPixelBufferGetBytesPerRow(buffer)
    let base = CVPixelBufferGetBaseAddress(buffer)!.assumingMemoryBound(to: UInt8.self)
    let tw = min(THUMB_WIDTH, width)
    let th = max(1, height * tw / width)
    var pixels = [UInt8](repeating: 0, count: tw * th)
    for ty in 0..<th {
        let y0 = ty * height / th, y1 = max(y0 + 1, (ty + 1) * height / th)
        for tx in 0..<tw {
            let x0 = tx * width / tw, x1 = max(x0 + 1, (tx + 1) * width / tw)
            // Every other pixel in each direction is plenty for an average.
            var sum = 0, count = 0
            var y = y0
            while y < y1 {
                var x = x0
                let row = base + y * rowBytes
                while x < x1 {
                    let p = row + x * 4 // B, G, R, A
                    sum += (Int(p[2]) * 299 + Int(p[1]) * 587 + Int(p[0]) * 114) / 1000
                    count += 1
                    x += 2
                }
                y += 2
            }
            pixels[ty * tw + tx] = UInt8(sum / count)
        }
    }
    return Thumb(pixels: pixels)
}

func writePNG(_ buffer: CVPixelBuffer, to url: URL) {
    CVPixelBufferLockBaseAddress(buffer, .readOnly)
    defer { CVPixelBufferUnlockBaseAddress(buffer, .readOnly) }
    let context = CGContext(
        data: CVPixelBufferGetBaseAddress(buffer),
        width: CVPixelBufferGetWidth(buffer), height: CVPixelBufferGetHeight(buffer),
        bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(buffer),
        space: CGColorSpace(name: CGColorSpace.sRGB)!,
        bitmapInfo: CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.noneSkipFirst.rawValue)
    guard let image = context?.makeImage(),
          let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil) else {
        fail("pages: cannot write \(url.path)")
    }
    CGImageDestinationAddImage(dest, image, nil)
    if !CGImageDestinationFinalize(dest) { fail("pages: cannot write \(url.path)") }
}

let args = CommandLine.arguments
guard args.count == 3 else { fail("usage: pages <video-file> <output-dir>") }
let outDir = URL(fileURLWithPath: args[2], isDirectory: true)

let asset = AVURLAsset(url: URL(fileURLWithPath: args[1]))
guard let track = asset.tracks(withMediaType: .video).first else {
    fail("pages: no video in \(args[1])")
}
let reader: AVAssetReader
do {
    reader = try AVAssetReader(asset: asset)
} catch {
    fail("pages: cannot read \(args[1]): \(error.localizedDescription)")
}
let output = AVAssetReaderTrackOutput(track: track, outputSettings: [
    kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
])
reader.add(output)
guard reader.startReading() else {
    fail("pages: cannot decode \(args[1]): \(reader.error?.localizedDescription ?? "unknown error")")
}
let duration = CMTimeGetSeconds(asset.duration)
let debug = ProcessInfo.processInfo.environment["PAGES_DEBUG"] != nil

func note(_ message: String) {
    if debug { FileHandle.standardError.write((message + "\n").data(using: .utf8)!) }
}

var nextSample = 0.0
var nextProgress = 1.0
var previous: (thumb: Thumb, sample: CMSampleBuffer)?  // the last frame compared
var stillSince = 0.0        // when the picture last changed
var settled = false         // the current still picture has been dealt with
var lastPage: Thumb?        // the page announced last
var pageCount = 0

/** Announces the picture in {@code sample} as a page unless it is the page announced last. */
func settle(_ thumb: Thumb, _ sample: CMSampleBuffer) {
    settled = true
    let fromLast = lastPage.map { changedShare($0, thumb) } ?? 1
    note(String(format: "%.2f settled, %.4f from last page", stillSince, fromLast))
    if fromLast <= CHANGED_SHARE { return } // the same page again
    lastPage = thumb
    pageCount += 1
    let png = outDir.appendingPathComponent(String(format: "page-%04d.png", pageCount))
    writePNG(CMSampleBufferGetImageBuffer(sample)!, to: png)
    tell(String(format: "page %.2f %@", stillSince, png.path))
}

/**
 * Compares the frame shown from {@code t} on with the one compared before it. Screen recordings
 * store a frame only when the screen changes, so a page that sits still shows up as a gap between
 * frames: the previous picture was still from {@code stillSince} until {@code t}.
 */
func compare(_ sample: CMSampleBuffer, at t: Double) {
    nextSample = t + SAMPLE_SECONDS
    let thumb = thumbnail(CMSampleBufferGetImageBuffer(sample)!)
    let moved = previous.map { changedShare($0.thumb, thumb) } ?? 1
    if moved > CHANGED_SHARE {
        note(String(format: "%.2f moving %.4f", t, moved))
        if let p = previous, !settled, t - stillSince >= STABLE_SECONDS { settle(p.thumb, p.sample) }
        stillSince = t
        settled = false
    } else if !settled, t - stillSince >= STABLE_SECONDS {
        settle(thumb, sample)
    }
    previous = (thumb, sample)
}

// Frames closer together than SAMPLE_SECONDS are skipped, except the last one before a gap: that
// is the picture that stays on screen.
var pending: (sample: CMSampleBuffer, t: Double)?
while let sample = output.copyNextSampleBuffer() {
    guard CMSampleBufferGetImageBuffer(sample) != nil else { continue }
    let t = CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(sample))
    if let p = pending, t - p.t >= SAMPLE_SECONDS { compare(p.sample, at: p.t) }
    pending = nil
    if t >= nextProgress {
        tell(String(format: "progress %.2f %.2f", t, duration))
        nextProgress = t + 1
    }
    if t >= nextSample { compare(sample, at: t) } else { pending = (sample, t) }
}
if let p = pending { compare(p.sample, at: p.t) }
if let p = previous, !settled, duration - stillSince >= STABLE_SECONDS { settle(p.thumb, p.sample) }

if reader.status == .failed {
    fail("pages: decoding stopped: \(reader.error?.localizedDescription ?? "unknown error")")
}
tell(String(format: "progress %.2f %.2f", duration, duration))
