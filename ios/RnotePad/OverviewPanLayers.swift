import UIKit

/// During a pan, the compositor translates the immutable overview and the
/// periodic paper independently. The normal vector/tile pipeline resumes on lift.
final class OverviewPanLayers {
  private let container = CALayer(), paper = CALayer(), ink = CALayer()
  private weak var document: NoteDocument?
  private let revision: Int
  private let zoom: CGFloat
  private let scale: CGFloat
  private let origin: CGPoint
  private let period: CGFloat
  private let viewport: CGRect
  private let inkOrigin: CGPoint

  init?(canvas: CanvasView, image: UIImage, rect: CGRect) {
    document = canvas.document
    revision = canvas.document.revision
    zoom = canvas.zoom
    scale = canvas.contentScaleFactor
    origin = canvas.offset
    viewport = canvas.bounds
    let spacing = max(8, point(canvas.document.background["pattern_size"]).x)
    period = spacing * (zoom < 0.3 ? 4 : 1) * zoom
    guard !viewport.isEmpty, period.isFinite, period > 0, period <= 256 else { return nil }
    inkOrigin = canvas.screen(rect.origin)
    let padding = ceil(period) + 1
    let extent = viewport.insetBy(dx: -padding, dy: -padding)
    let format = UIGraphicsImageRendererFormat()
    format.scale = scale
    format.opaque = true
    format.preferredRange = .standard
    let background = UIGraphicsImageRenderer(size: extent.size, format: format).image { renderer in
      let c = renderer.cgContext
      c.translateBy(x: canvas.offset.x-extent.minX, y: canvas.offset.y-extent.minY)
      c.scaleBy(x: canvas.zoom, y: canvas.zoom)
      canvas.drawPage(c, rect: CGRect(origin: canvas.world(extent.origin),
                                      size: CGSize(width: extent.width/canvas.zoom, height: extent.height/canvas.zoom)))
    }
    CATransaction.begin()
    CATransaction.setDisableActions(true)
    container.contentsScale = scale
    paper.contentsScale = scale
    ink.contentsScale = scale
    container.name = "Infinite canvas pan"
    container.frame = viewport
    container.masksToBounds = true
    paper.anchorPoint = .zero
    paper.bounds = CGRect(origin: .zero, size: extent.size)
    paper.contents = background.cgImage
    ink.anchorPoint = .zero
    ink.bounds = CGRect(origin: .zero, size: CGSize(width: rect.width*zoom, height: rect.height*zoom))
    ink.contents = image.cgImage
    container.addSublayer(paper)
    container.addSublayer(ink)
    canvas.layer.insertSublayer(container, at: 0)
    move(to: origin)
    CATransaction.commit()
  }

  func matches(_ canvas: CanvasView) -> Bool {
    canvas.document === document && canvas.document.revision == revision &&
      canvas.zoom == zoom && canvas.bounds == viewport && canvas.contentScaleFactor == scale
  }

  func move(to offset: CGPoint) {
    let x = offset.x-origin.x, y = offset.y-origin.y
    let padding = ceil(period)+1
    CATransaction.begin()
    CATransaction.setDisableActions(true)
    paper.position = CGPoint(x: -padding+x.truncatingRemainder(dividingBy: period),
                             y: -padding+y.truncatingRemainder(dividingBy: period))
    ink.position = CGPoint(x: inkOrigin.x+x, y: inkOrigin.y+y)
    CATransaction.commit()
  }

  func remove() { container.removeFromSuperlayer() }
}
