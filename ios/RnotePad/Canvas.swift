import UIKit

enum Tool: String, CaseIterable {
  case pen = "Pen"
  case marker = "Marker"
  case eraser = "Eraser"
  case select = "Select"
  case shape = "Shape"
  case text = "Text"
  case hand = "Hand"
  var icon: String {
    switch self {
    case .pen: return "pencil.tip"
    case .marker: return "highlighter"
    case .eraser: return "eraser"
    case .select: return "lasso"
    case .shape: return "square.on.circle"
    case .text: return "textformat"
    case .hand: return "hand.draw"
    }
  }
}
final class CanvasView: UIView, UIGestureRecognizerDelegate, UIPencilInteractionDelegate {
  var document: NoteDocument
  var tool: Tool = .pen {
    didSet {
      if oldValue != tool {
        previousTool = oldValue
        penAudio.stop()
        cancelConstruction()
        selected.removeAll()
      }
      updateGestures()
      setNeedsDisplay()
    }
  }
  var previousTool: Tool = .pen
  let penAudio = PenAudioPlayer()
  var inkColor = UIColor.black
  var inkWidth = 2.0
  var fillColor = UIColor.clear
  var pathMode = 2
  var textureDensity = 5.0
  var lineCap = "straight", lineStyle = "solid", roughFill = "hachure", shapeConstraint = "none"
  var selectorMode = "rectangle", aspectLocked = false, splitEraser = false
  var toolsMode = "vertical"
  var textFamily = "serif", textAlignment = "start"
  var textTraits: UIFontDescriptor.SymbolicTraits = []
  var textUnderline = false, textStrike = false
  var hiddenTextID: UUID?
  var constructionEvents: [JSON] = []
  var constructionPreview: NativeComposition?
  var selectionTransform: SelectionTransform?
  var gestureOriginals: [UUID: JSON] = [:]
  var laserPoints: [CGPoint] = []

  var shape = "line"
  var shapeStyle = "smooth"
  var brushStyle = "smooth"
  var pressureCurve = "linear"
  var textSize = 32.0
  var lasso = false
  private var strokeSeed: UInt64 = 1
  private var lassoPoints: [CGPoint] = []
  var fillShape = false
  var pencilOnly = true {
    didSet {
      if oldValue != pencilOnly { cancelStroke() }
      updateGestures()
    }
  }
  var zoom: CGFloat = 1
  var offset = CGPoint(x: 50, y: 40)
  var selected = Set<UUID>()
  var onStatus: (() -> Void)?
  var onPencilContact: ((Bool, TimeInterval) -> Void)?
  var onPencilShortcut: ((PencilGesture) -> Void)?
  var onText: ((CGPoint, Element?) -> Void)?
  private var points: [InkPoint] = []
  private var preview: Element?
  private var liveInk: LiveInk?
  private var start = CGPoint.zero
  private var last = CGPoint.zero
  private var dragging = false
  private var selectionEdited = false
  private var selectionRect: CGRect?
  private var gestureOffset = CGPoint.zero
  private var gestureZoom: CGFloat = 1
  private var gestureAnchor = CGPoint.zero
  private var activeTouch: UITouch?
  private var paperTexture: (name: String, step: CGFloat, zoom: CGFloat, scale: CGFloat, color: CGColor, image: CGImage)?
  private var cachedCanvas: UIImage?
  let strokeIndex = StrokeIndex()
  let inkTiles = InkTiles()
  private var panLayers: OverviewPanLayers?
  private var cachedKey = ""
  private var erased = false
  private lazy var pan = UIPanGestureRecognizer(target: self, action: #selector(panned(_:)))
  private lazy var pinch = UIPinchGestureRecognizer(target: self, action: #selector(pinched(_:)))
  init(document: NoteDocument) {
    self.document = document
    super.init(frame: .zero)
    backgroundColor = UIColor(red: 0.93, green: 0.94, blue: 0.96, alpha: 1)
    isMultipleTouchEnabled = true
    accessibilityIdentifier = "canvas"
    accessibilityLabel = "Drawing canvas"
    addGestureRecognizer(pan)
    addGestureRecognizer(pinch)
    pan.delegate = self
    pinch.delegate = self
    let pencil = UIPencilInteraction()
    pencil.delegate = self
    addInteraction(pencil)
    updateGestures()
    inkTiles.didRefine = { [weak self] in
      self?.cachedKey = ""
      self?.setNeedsDisplay()
    }
  }
  required init?(coder: NSCoder) { fatalError() }
  func updateGestures() {
    pan.minimumNumberOfTouches = (tool == .hand && toolsMode == "move") || pencilOnly ? 1 : 2
    let fingers = [NSNumber(value: UITouch.TouchType.direct.rawValue)]
    pan.allowedTouchTypes = fingers
    pinch.allowedTouchTypes = fingers
  }
  func pencilInteractionDidTap(_ interaction: UIPencilInteraction) {
    onPencilShortcut?(.doubleTap)
  }
  @available(iOS 17.5, *)
  func pencilInteraction(
    _ interaction: UIPencilInteraction, didReceiveTap tap: UIPencilInteraction.Tap
  ) {
    onPencilShortcut?(.doubleTap)
  }
  @available(iOS 17.5, *)
  func pencilInteraction(
    _ interaction: UIPencilInteraction, didReceiveSqueeze squeeze: UIPencilInteraction.Squeeze
  ) {
    if squeeze.phase == .ended { onPencilShortcut?(.squeeze) }
  }
  func world(_ p: CGPoint) -> CGPoint {
    CGPoint(x: (p.x - offset.x) / zoom, y: (p.y - offset.y) / zoom)
  }
  func screen(_ p: CGPoint) -> CGPoint {
    CGPoint(x: p.x * zoom + offset.x, y: p.y * zoom + offset.y)
  }
  var visibleWorld: CGRect {
    CGRect(
      origin: world(.zero), size: CGSize(width: bounds.width / zoom, height: bounds.height / zoom))
  }
  var selectionBounds: CGRect {
    document.elements.filter { selected.contains($0.id) }.reduce(CGRect.null) {
      $0.union($1.bounds)
    }
  }
  override func draw(_ rect: CGRect) {
    if let panLayers {
      if canCompositePan && panLayers.matches(self) { return }
      endCompositedPan()
    }
    guard bounds.width > 0, bounds.height > 0, let c = UIGraphicsGetCurrentContext() else { return }
    let key = "\(ObjectIdentifier(document))-\(document.revision)-\(offset)-\(zoom)-\(bounds.size)"
    // Reuse the committed canvas while Pencil samples arrive. This keeps
    // stroke latency independent of the number of existing vector objects.
    let editingSelection = activeTouch != nil && (tool == .select || tool == .eraser)
    func paintCommitted(_ context: CGContext) {
      context.saveGState()
      defer { context.restoreGState() }
      context.translateBy(x: offset.x, y: offset.y)
      context.scaleBy(x: zoom, y: zoom)
      drawPage(context, rect: visibleWorld)
      context.saveGState()
      if document.config["layout"] as? String == "fixed_size" {
        context.clip(to: document.paperRect)
      }
      if editingSelection {
        inkTiles.clear()
        strokeIndex.invalidate()
        strokeIndex.synchronize(document)
        for key in strokeIndex.keys(in: visibleWorld) {
          let element = document.elements[key]
          if element.id != hiddenTextID { element.draw(context) }
        }
      } else {
        inkTiles.draw(document, index: strokeIndex, visible: visibleWorld, zoom: zoom,
                      scale: contentScaleFactor, hidden: hiddenTextID)
      }
      context.restoreGState()
    }
    if activeTouch != nil && liveInk == nil && !editingSelection {
      if key != cachedKey || cachedCanvas == nil {
        let format = UIGraphicsImageRendererFormat()
        format.opaque = true
        format.scale = contentScaleFactor
        cachedCanvas = UIGraphicsImageRenderer(size: bounds.size, format: format).image {
          paintCommitted($0.cgContext)
        }
        cachedKey = key
      }
      cachedCanvas?.draw(in: bounds)
    } else {
      paintCommitted(c)
    }
    c.translateBy(x: offset.x, y: offset.y)
    c.scaleBy(x: zoom, y: zoom)
    c.saveGState()
    if document.config["layout"] as? String == "fixed_size" { c.clip(to: document.paperRect) }
    constructionPreview?.draw(c)
    drawLaser(c)
    preview?.draw(c)
    c.restoreGState()
    if !selected.isEmpty { drawSelectionHandles(c) }
    if let r = selectionRect {
      let p = UIBezierPath()
      if lasso, let first = lassoPoints.first {
        p.move(to: first)
        for point in lassoPoints.dropFirst() { p.addLine(to: point) }
        p.close()
      } else {
        p.append(UIBezierPath(rect: r))
      }
      UIColor.systemBlue.withAlphaComponent(0.08).setFill()
      p.fill()
      UIColor.systemBlue.setStroke()
      p.lineWidth = 1 / zoom
      p.stroke()
    }
  }
  var orderedElements: [Element] {
    strokeIndex.synchronize(document)
    return strokeIndex.keys(in: nil).map { document.elements[$0] }
  }
  func drawPage(_ c: CGContext, rect: CGRect, exporting: Bool = false) {
    let renderZoom: CGFloat = exporting ? 1 : zoom
    c.saveGState()
    defer { c.restoreGState() }
    let bg = document.background
    let bounded = ["fixed_size", "continuous_vertical"].contains(
      document.config["layout"] as? String ?? "")
    let paper = bounded ? document.paperRect : rect
    if bounded {
      c.setFillColor(UIColor(red: 0.90, green: 0.92, blue: 0.94, alpha: 1).cgColor)
      c.fill(rect)
      c.clip(to: paper)
    }
    c.setFillColor(rgba(bg["color"], fallback: .white).cgColor)
    c.fill(rect)
    let visible = rect.intersection(paper)
    guard !visible.isNull else { return }
    let pattern = bg["pattern"] as? String ?? "dots"
    let spacing = max(8, RnotePad.point(bg["pattern_size"]).x)
    let step = renderZoom < 0.3 ? spacing * 4 : spacing
    let patternColor = rgba(bg["pattern_color"], fallback: .lightGray).cgColor
    c.setFillColor(patternColor)
    c.setStrokeColor(patternColor)
    c.setLineWidth(0.5 / renderZoom)
    let x0 = floor(visible.minX / step) * step
    let y0 = floor(visible.minY / step) * step
    if !exporting && pattern != "none" && step.isFinite && step <= 4096 {
      drawPaperTexture(c, name: pattern, step: step, color: patternColor)
    } else if pattern == "dots" {
      for x in stride(from: x0, through: visible.maxX, by: step) {
        for y in stride(from: y0, through: visible.maxY, by: step) {
          c.fillEllipse(in: CGRect(x: x - 0.8, y: y - 0.8, width: 1.6, height: 1.6))
        }
      }
    } else if pattern != "none" {
      for y in stride(from: y0, through: visible.maxY, by: step) {
        c.move(to: CGPoint(x: visible.minX, y: y))
        c.addLine(to: CGPoint(x: visible.maxX, y: y))
      }
      if pattern != "lines" {
        for x in stride(from: x0, through: visible.maxX, by: step) {
          c.move(to: CGPoint(x: x, y: visible.minY))
          c.addLine(to: CGPoint(x: x, y: visible.maxY))
        }
      }
      c.strokePath()
    }
    if bounded && !exporting {
      c.setStrokeColor(UIColor.lightGray.cgColor)
      c.setLineWidth(1 / renderZoom)
      c.stroke(paper)
      let pageHeight = document.pageSize.height
      for y in stride(
        from: ceil(max(0, visible.minY) / pageHeight) * pageHeight, through: visible.maxY,
        by: pageHeight)
      {
        c.move(to: CGPoint(x: 0, y: y))
        c.addLine(to: CGPoint(x: paper.width, y: y))
      }
      c.strokePath()
    }
  }
  private func drawPaperTexture(_ c: CGContext, name: String, step: CGFloat, color: CGColor) {
    if paperTexture?.name != name || paperTexture?.step != step || paperTexture?.zoom != zoom
        || paperTexture?.scale != contentScaleFactor || paperTexture?.color != color {
      let format = UIGraphicsImageRendererFormat()
      format.scale = min(512, max(1, (step * zoom * contentScaleFactor).rounded())) / step
      format.preferredRange = .standard
      let image = UIGraphicsImageRenderer(size: CGSize(width: step, height: step), format: format).image { renderer in
        let ctx = renderer.cgContext
        let mid = step / 2
        if name == "dots" {
          ctx.setFillColor(color)
          ctx.fillEllipse(in: CGRect(x: mid - 0.8, y: mid - 0.8, width: 1.6, height: 1.6))
        } else {
          ctx.setStrokeColor(color)
          ctx.setLineWidth(0.5 / zoom)
          ctx.move(to: CGPoint(x: 0, y: mid))
          ctx.addLine(to: CGPoint(x: step, y: mid))
          if name != "lines" {
            ctx.move(to: CGPoint(x: mid, y: 0))
            ctx.addLine(to: CGPoint(x: mid, y: step))
          }
          ctx.strokePath()
        }
      }
      if let cg = image.cgImage { paperTexture = (name, step, zoom, contentScaleFactor, color, cg) }
    }
    if let texture = paperTexture {
      c.draw(texture.image, in: CGRect(x: -step / 2, y: -step / 2, width: step, height: step), byTiling: true)
    }
  }
  func allowsDrawingInput(_ type: UITouch.TouchType) -> Bool {
    type == .pencil || !pencilOnly
  }
  override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
    let pencil = touches.first { $0.type == .pencil }
    if let pencil { endCompositedPan(); onPencilContact?(true, pencil.timestamp) }
    guard activeTouch == nil, let t = pencil ?? touches.first, !(tool == .hand && toolsMode == "move"),
      allowsDrawingInput(t.type)
    else { return }
    if t.type != .pencil && (event?.allTouches?.filter { $0.phase != .ended }.count ?? 1) > 1 {
      cancelStroke()
      return
    }
    if tool != .shape || constructionEvents.isEmpty {
      strokeSeed = UInt64.random(in: 0...UInt64(UInt32.max))
    }
    lassoPoints = []
    activeTouch = t
    start = world(t.location(in: self))
    last = start
    points = []
    erased = false
    if tool == .text {
      onText?(
        start,
        document.elements.reversed().first {
          $0.kind == "textstroke" && $0.hit(start, tolerance: 2)
        })
      activeTouch = nil
      return
    }
    if tool == .hand {
      gestureOriginals = Dictionary(
        uniqueKeysWithValues: document.elements.filter { $0.bounds.minY >= start.y }.map {
          ($0.id, $0.raw)
        })
      if toolsMode == "vertical" { document.checkpoint() }
      if toolsMode == "laser" { laserPoints = [start] }
    } else if tool == .shape {
      feedConstruction(start, phase: "down")
    } else if tool == .select {
      selectionEdited = false
      selectionTransform = hitSelectionHandle(start)
      gestureOriginals = Dictionary(
        uniqueKeysWithValues: document.elements.filter { selected.contains($0.id) }.map {
          ($0.id, $0.raw)
        })
      dragging = selectionTransform != nil || (!selected.isEmpty && selectionBounds.contains(start))
      if !dragging,
        let e = orderedElements.reversed().first(where: { $0.hit(start, tolerance: 8 / zoom) })
      {
        if selectorMode == "single" {
          if selected.contains(e.id) { selected.remove(e.id) } else { selected.insert(e.id) }
        } else {
          selected = [e.id]
        }
        dragging = true
        gestureOriginals = Dictionary(
          uniqueKeysWithValues: document.elements.filter { selected.contains($0.id) }.map {
            ($0.id, $0.raw)
          })
      }
      if !dragging {
        selected.removeAll()
        selectionRect = CGRect(origin: start, size: .zero)
        lassoPoints = [start]
      }
    } else if tool == .eraser {
      erase(start)
    } else {
      append(t, event: event)
    }
    if liveInk == nil { setNeedsDisplay() }
    onStatus?()
  }
  override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
    guard let t = activeTouch, touches.contains(t) else { return }
    let p = world(t.location(in: self))
    if tool == .hand {
      updateAuxiliaryTool(p)
    } else if tool == .shape {
      feedConstruction(p, phase: "down")
    } else if tool == .select {
      if dragging {
        guard hypot(p.x - last.x, p.y - last.y) > 0.25 / zoom else { return }
        if !selectionEdited {
          document.checkpoint()
          selectionEdited = true
        }
        if let selectionTransform {
          applySelectionTransform(selectionTransform, at: p)
        } else {
          let transform = CGAffineTransform(translationX: p.x - last.x, y: p.y - last.y)
          for e in document.elements where selected.contains(e.id) { e.apply(transform) }
        }
      } else {
        selectionRect = CGRect(
          x: min(start.x, p.x), y: min(start.y, p.y), width: abs(p.x - start.x),
          height: abs(p.y - start.y))
        lassoPoints.append(p)
      }
    } else if tool == .eraser {
      erase(p)
    } else {
      append(t, event: event)
    }
    if tool == .pen || tool == .marker, hypot(p.x - last.x, p.y - last.y) * zoom > 0.2 {
      penAudio.moved(marker: tool == .marker)
    }
    last = p
    if liveInk == nil { setNeedsDisplay() }
  }
  override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
    if let pencil = touches.first(where: { $0.type == .pencil }) {
      onPencilContact?(false, pencil.timestamp)
    }
    guard let t = activeTouch, touches.contains(t) else { return }
    penAudio.stop()
    if tool == .hand {
      if toolsMode == "vertical" { document.notify() }
      if toolsMode == "laser" {
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in
          self?.laserPoints = []
          self?.setNeedsDisplay()
        }
      }
    } else if tool == .shape {
      feedConstruction(world(t.location(in: self)), phase: "up")
    } else if tool == .select {
      if let r = selectionRect {
        if selectorMode == "intersect" {
          selected = Set(
            document.elements.filter { element in
              lassoPoints.contains { element.hit($0, tolerance: 8 / zoom) }
            }.map(\.id))
        } else if lasso && lassoPoints.count > 2 {
          let path = UIBezierPath()
          path.move(to: lassoPoints[0])
          for p in lassoPoints.dropFirst() { path.addLine(to: p) }
          path.close()
          selected = Set(
            document.elements.filter { e in
              path.contains(CGPoint(x: e.bounds.midX, y: e.bounds.midY))
                || e.ink.contains { path.contains($0.p) }
                || [
                  CGPoint(x: e.bounds.minX, y: e.bounds.minY),
                  CGPoint(x: e.bounds.maxX, y: e.bounds.maxY),
                ].contains { path.contains($0) }
            }.map(\.id))
        } else {
          selected = Set(document.elements.filter { r.intersects($0.bounds) }.map(\.id))
        }
      }
      if selectionEdited { document.notify() }
      selectionRect = nil
    } else if tool == .eraser {
      if erased { document.notify() }
    } else {
      append(t, event: event)
      if let committed = liveInk?.finish() {
        document.add(committed)
      } else if let preview {
        if preview.kind == "brushstroke", let path = NativeComposition.model(points, mode: pathMode)
        {
          var body = preview.body
          body["path"] = path
          preview.raw = ["brushstroke": body]
        }
        preview.isPreview = false
        preview.rebuild()
        document.add(preview)
      }
    }
    activeTouch = nil
    liveInk = nil
    preview = nil
    points = []
    setNeedsDisplay()
    onStatus?()
  }
  override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
    if let pencil = touches.first(where: { $0.type == .pencil }) {
      onPencilContact?(false, pencil.timestamp)
    }
    if let activeTouch, touches.contains(activeTouch) { cancelStroke() }
  }
  func invalidateCommittedCanvas() {
    inkTiles.clear()
    strokeIndex.invalidate()
    cachedKey = ""
    setNeedsDisplay()
  }
  func cancelStroke() {
    penAudio.stop()
    if activeTouch != nil
      && ((tool == .select && selectionEdited) || (tool == .eraser && erased)
        || (tool == .hand && toolsMode == "vertical"))
    {
      document.undo()
    }
    activeTouch = nil
    liveInk = nil
    preview = nil
    points = []
    selectionRect = nil
    setNeedsDisplay()
  }
  private func append(_ touch: UITouch, event: UIEvent?) {
    let before = points.count
    for t in event?.coalescedTouches(for: touch) ?? [touch] {
      let p = world(t.preciseLocation(in: self))
      if let last = points.last, hypot(last.p.x - p.x, last.p.y - p.y) < 0.15 { continue }
      let pressure =
        t.type == .pencil
        ? max(0, min(1, Double(t.force / max(t.maximumPossibleForce, 0.01)))) : 0.5
      points.append(InkPoint(p: p, pressure: pressure, time: t.timestamp))
    }
    guard points.count > before else { return }
    if before == 0 { liveInk = LiveInk(first: points[0], canvas: self, seed: strokeSeed) }
    if let liveInk {
      liveInk.append(points[max(1,before)...], canvas: self)
    } else {
      preview = NoteDocument.brush(
        points, color: inkColor,
        width: inkWidth, marker: tool == .marker,
        preview: true, styleName: brushStyle, curve: pressureCurve, seed: strokeSeed,
        density: textureDensity)
    }
  }
  private func erase(_ p: CGPoint) {
    let hits = document.elements.filter { $0.hit(p, tolerance: inkWidth / 2) }.map(
      \.id)
    guard !hits.isEmpty else { return }
    if !erased {
      document.checkpoint()
      erased = true
    }
    if splitEraser {
      var replacements: [Element] = []
      for element in document.elements {
        guard hits.contains(element.id) else {
          replacements.append(element)
          continue
        }
        guard element.kind == "brushstroke", !element.ink.isEmpty else { continue }
        var dense: [InkPoint] = []
        for (index, next) in element.ink.enumerated() {
          if index == 0 {
            dense.append(next)
            continue
          }
          let prev = element.ink[index - 1]
          let count = max(
            1, Int(ceil(hypot(next.p.x - prev.p.x, next.p.y - prev.p.y) / max(1, inkWidth / 4))))
          for i in 1...min(count, 10000) {
            let t = Double(i) / Double(count)
            dense.append(
              InkPoint(
                p: CGPoint(
                  x: prev.p.x + (next.p.x - prev.p.x) * t, y: prev.p.y + (next.p.y - prev.p.y) * t),
                pressure: prev.pressure + (next.pressure - prev.pressure) * t))
          }
        }
        var pieces: [[InkPoint]] = []
        var piece: [InkPoint] = []
        for sample in dense {
          if hypot(sample.p.x - p.x, sample.p.y - p.y) < inkWidth / 2 + element.width
            * sample.pressure / 2
          {
            if !piece.isEmpty {
              pieces.append(piece)
              piece = []
            }
          } else {
            piece.append(sample)
          }
        }
        if !piece.isEmpty { pieces.append(piece) }
        for part in pieces {
          var body = element.body
          body["path"] = [
            "start": part[0].json,
            "segments": part.dropFirst().map { ["lineto": ["end": $0.json]] },
          ]
          replacements.append(Element(raw: ["brushstroke": body], layer: element.layer))
        }
      }
      document.elements = replacements
    } else {
      document.elements.removeAll { hits.contains($0.id) }
    }

  }
  private var canCompositePan: Bool {
    window != nil && activeTouch == nil && selected.isEmpty && hiddenTextID == nil &&
      constructionPreview == nil && laserPoints.isEmpty &&
      document.config["layout"] as? String == "infinite"
  }

  private func endCompositedPan() {
    guard let panLayers else { return }
    panLayers.remove()
    self.panLayers = nil
    setNeedsDisplay()
  }

  @objc func panned(_ g: UIPanGestureRecognizer) {
    if g.state == .began {
      cancelStroke()
      gestureOffset = offset
      if canCompositePan, let ink = inkTiles.panImage(for: document, at: zoom * contentScaleFactor) {
        panLayers = OverviewPanLayers(canvas: self, image: ink.image, rect: ink.rect)
      }
    }
    let d = g.translation(in: self)
    offset = CGPoint(x: gestureOffset.x + d.x, y: gestureOffset.y + d.y)
    if let panLayers, canCompositePan, panLayers.matches(self), g.state == .began || g.state == .changed {
      panLayers.move(to: offset)
    } else {
      endCompositedPan()
      setNeedsDisplay()
    }
    onStatus?()
  }
  @objc func pinched(_ g: UIPinchGestureRecognizer) {
    endCompositedPan()
    if g.state == .began {
      cancelStroke()
      gestureZoom = zoom
      gestureAnchor = world(g.location(in: self))
    }
    zoom = max(0.1, min(8, gestureZoom * g.scale))
    let p = g.location(in: self)
    offset = CGPoint(x: p.x - gestureAnchor.x * zoom, y: p.y - gestureAnchor.y * zoom)
    setNeedsDisplay()
    onStatus?()
  }
  override func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
    activeTouch?.type != .pencil
  }
  func gestureRecognizer(
    _ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer
  ) -> Bool { false }
  func fitContent() {
    let r =
      document.config["layout"] as? String == "fixed_size"
      ? document.paperRect : document.elements.reduce(CGRect.null) { $0.union($1.bounds) }
    if r.isNull {
      zoom = 1
      offset = CGPoint(x: 50, y: 40)
    } else {
      zoom = max(
        0.1,
        min(
          2, min((bounds.width - 100) / max(r.width, 1), (bounds.height - 100) / max(r.height, 1))))
      offset = CGPoint(x: bounds.midX - r.midX * zoom, y: bounds.midY - r.midY * zoom)
    }
    setNeedsDisplay()
    onStatus?()
  }
  func transformSelection(scale: Double = 1, angle: Double = 0) {
    let r = selectionBounds
    guard !r.isNull else { return }
    document.checkpoint()
    let t = CGAffineTransform(translationX: -r.midX, y: -r.midY).concatenating(
      CGAffineTransform(scaleX: scale, y: scale)
    ).concatenating(CGAffineTransform(rotationAngle: angle)).concatenating(
      CGAffineTransform(translationX: r.midX, y: r.midY))
    for e in document.elements where selected.contains(e.id) { e.apply(t) }
    document.notify()
  }
  func deleteSelection() {
    guard !selected.isEmpty else { return }
    document.checkpoint()
    document.elements.removeAll { selected.contains($0.id) }
    selected.removeAll()
    document.notify()
  }
  func duplicateSelection() {
    let copies = document.elements.filter { selected.contains($0.id) }.map {
      Element(raw: $0.raw, layer: $0.layer)
    }
    guard !copies.isEmpty else { return }
    document.checkpoint()
    for e in copies { e.apply(CGAffineTransform(translationX: 24, y: 24)) }
    document.elements.append(contentsOf: copies)
    selected = Set(copies.map(\.id))
    document.notify()
  }
}

enum SelectionTransform {
  case resize(fixed: CGPoint, initial: CGPoint)
  case rotate(center: CGPoint, angle: Double)
}
extension CanvasView {
  func shapeStyleData() -> JSON {
    let style: JSON = [
      "stroke_width": inkWidth, "stroke_color": colorJSON(inkColor),
      "fill_color": fillShape ? colorJSON(fillColor) : NSNull(), "line_cap": lineCap,
      "line_style": lineStyle, "pressure_curve": "const", "fill_style": roughFill,
      "hachure_angle": -0.715585, "seed": strokeSeed,
    ]
    return [shapeStyle: style]
  }
  func feedConstruction(_ p: CGPoint, phase: String) {
    constructionEvents.append(["phase": phase, "pos": [p.x, p.y], "pressure": 1])
    let constraints: JSON = [
      "enabled": shapeConstraint != "none",
      "ratios": shapeConstraint == "none" ? [] : [shapeConstraint],
    ]
    guard
      let result = NativeComposition.buildShape([
        "kind": shape, "events": constructionEvents, "style": shapeStyleData(), "zoom": zoom,
        "constraints": constraints,
      ]), result["error"] == nil
    else { return }
    if result["finished"] as? Bool == true {
      let elements = (result["strokes"] as? [JSON] ?? []).map { Element(raw: $0) }
      if !elements.isEmpty {
        document.checkpoint()
        document.elements.append(contentsOf: elements)
        document.notify()
      }
      constructionEvents = []
      constructionPreview = nil
    } else {
      constructionPreview = NativeComposition(result: result)
    }
    setNeedsDisplay()
  }
  func finishConstruction() {
    if let last = constructionEvents.last {
      feedConstruction(RnotePad.point(last["pos"]), phase: "finish")
    }
  }
  func cancelConstruction() {
    constructionEvents = []
    constructionPreview = nil
    setNeedsDisplay()
  }
  func selectionNodes() -> [CGPoint] {
    let r = selectionBounds
    let d = 9 / zoom
    guard !r.isNull else { return [] }
    return [
      CGPoint(x: r.minX - d, y: r.minY - d), CGPoint(x: r.maxX + d, y: r.minY - d),
      CGPoint(x: r.minX - d, y: r.maxY + d), CGPoint(x: r.maxX + d, y: r.maxY + d),
      CGPoint(x: r.maxX + 9 / zoom, y: r.midY),
    ]
  }
  func hitSelectionHandle(_ p: CGPoint) -> SelectionTransform? {
    let nodes = selectionNodes()
    guard nodes.count == 5 else { return nil }
    for (i, node) in nodes.enumerated() where hypot(node.x - p.x, node.y - p.y) <= 16 / zoom {
      if i == 4 {
        let center = CGPoint(x: selectionBounds.midX, y: selectionBounds.midY)
        return .rotate(center: center, angle: atan2(p.y - center.y, p.x - center.x))
      }
      return .resize(fixed: nodes[3 - i], initial: node)
    }
    return nil
  }
  func applySelectionTransform(_ gesture: SelectionTransform, at p: CGPoint) {
    let transform: CGAffineTransform
    switch gesture {
    case .resize(let fixed, let initial):
      var x = max(0.02, (p.x - fixed.x) / (initial.x - fixed.x))
      var y = max(0.02, (p.y - fixed.y) / (initial.y - fixed.y))
      if aspectLocked {
        let scale = max(x, y)
        x = scale
        y = scale
      }
      transform = CGAffineTransform(translationX: -fixed.x, y: -fixed.y).concatenating(
        CGAffineTransform(scaleX: x, y: y)
      ).concatenating(CGAffineTransform(translationX: fixed.x, y: fixed.y))
    case .rotate(let center, let angle):
      transform = CGAffineTransform(translationX: -center.x, y: -center.y).concatenating(
        CGAffineTransform(rotationAngle: atan2(p.y - center.y, p.x - center.x) - angle)
      ).concatenating(CGAffineTransform(translationX: center.x, y: center.y))
    }
    for e in document.elements where selected.contains(e.id) {
      if let raw = gestureOriginals[e.id] {
        e.raw = raw
        e.apply(transform)
      }
    }
  }
  func drawSelectionHandles(_ c: CGContext) {
    let r = selectionBounds
    guard !r.isNull else { return }
    UIColor.systemBlue.withAlphaComponent(0.06).setFill()
    UIBezierPath(rect: r).fill()
    UIColor.systemBlue.setStroke()
    let box = UIBezierPath(rect: r)
    box.lineWidth = 1.5 / zoom
    box.stroke()
    let nodes = selectionNodes()
    let size = 18 / zoom
    for (i, node) in nodes.enumerated() {
      let rect = CGRect(x: node.x - size / 2, y: node.y - size / 2, width: size, height: size)
      let path =
        i == 4
        ? UIBezierPath(ovalIn: rect) : UIBezierPath(roundedRect: rect, cornerRadius: 3 / zoom)
      UIColor.systemBackground.setFill()
      path.fill()
      UIColor.systemBlue.setStroke()
      path.lineWidth = 1.5 / zoom
      path.stroke()
      if i == 4 {
        let stem = UIBezierPath()
        stem.move(to: CGPoint(x: r.maxX, y: r.midY))
        stem.addLine(to: CGPoint(x: node.x - size / 2, y: node.y))
        stem.lineWidth = 1 / zoom
        stem.stroke()
      }
    }
  }
  func updateAuxiliaryTool(_ p: CGPoint) {
    switch toolsMode {
    case "vertical":
      for e in document.elements {
        if let original = gestureOriginals[e.id] {
          e.raw = original
          e.apply(CGAffineTransform(translationX: 0, y: p.y - start.y))
        }
      }
      invalidateCommittedCanvas()
    case "zoom": zoomBy(exp((last.y - p.y) * zoom / 160))
    case "laser":
      laserPoints.append(p)
      if laserPoints.count > 120 { laserPoints.removeFirst() }
    default: break
    }
  }
  func drawLaser(_ c: CGContext) {
    guard let first = laserPoints.first else { return }
    let path = UIBezierPath()
    path.move(to: first)
    for p in laserPoints.dropFirst() { path.addLine(to: p) }
    UIColor.systemRed.withAlphaComponent(0.8).setStroke()
    path.lineWidth = 3 / zoom
    path.lineCapStyle = .round
    path.stroke()
  }
  func zoomBy(_ factor: Double) {
    let center = world(CGPoint(x: bounds.midX, y: bounds.midY))
    zoom = max(0.1, min(8, zoom * factor))
    offset = CGPoint(x: bounds.midX - center.x * zoom, y: bounds.midY - center.y * zoom)
    setNeedsDisplay()
    onStatus?()
  }
  func fitPageWidth() {
    zoom = max(0.1, min(8, (bounds.width - 100) / document.pageSize.width))
    offset = CGPoint(x: 50, y: 50)
    setNeedsDisplay()
    onStatus?()
  }
  func invertSelectionColors() {
    guard !selected.isEmpty else { return }
    document.checkpoint()
    func invert(_ value: Any) -> Any {
      if var object = value as? JSON {
        if object["r"] != nil && object["g"] != nil && object["b"] != nil {
          let r = number(object["r"])
          let g = number(object["g"])
          let b = number(object["b"])
          let delta = 1 - max(r, g, b) - min(r, g, b)
          object["r"] = r + delta
          object["g"] = g + delta
          object["b"] = b + delta
          return object
        }
        for (key, value) in object { object[key] = invert(value) }
        return object
      }
      if let array = value as? [Any] { return array.map(invert) }
      return value
    }
    for e in document.elements where selected.contains(e.id) {
      e.raw = invert(e.raw) as? JSON ?? e.raw
      e.rebuild()
    }
    document.notify()
  }
}
