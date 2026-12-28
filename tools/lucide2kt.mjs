// node lucide2kt.mjs <iconsDir> <out.kt>
import fs from 'fs'
import path from 'path'
import { pathToFileURL } from 'url'

const [dir, out] = process.argv.slice(2)
const names = ["arrow-left","search","plus","square-plus","mic","refresh-cw","menu","user","x","check","clock","bookmark","settings","info","bug","download","puzzle","chevron-right","globe","triangle-alert","image","rotate-ccw","pencil","layout-grid","trash-2","grip-vertical","copy","share-2","external-link","camera","video","folder","file","circle-alert","image-down","folder-plus","folder-input","ellipsis-vertical","bookmark-x","bookmark-plus","languages","monitor","smartphone","text-search","chevron-up","chevron-down","lock","lock-open","key-round","user-plus","image-off","users","house","eraser","shield-check","save","sun","moon","cloud","cloud-sun","cloud-moon","cloud-fog","cloud-drizzle","cloud-rain","cloud-snow","cloud-lightning","venetian-mask"]

const FILLED = []
const camel = n => n.split('-').map(p => p[0].toUpperCase() + p.slice(1)).join('').replace(/^(\d)/, '_$1')
const num = v => Number(v)

function toPath(tag, a) {
  switch (tag) {
    case 'path': return a.d
    case 'circle': { const cx = num(a.cx), cy = num(a.cy), r = num(a.r); return `M${cx - r} ${cy}a${r} ${r} 0 1 0 ${2 * r} 0a${r} ${r} 0 1 0 ${-2 * r} 0` }
    case 'line': return `M${a.x1} ${a.y1}L${a.x2} ${a.y2}`
    case 'polyline': case 'polygon': { const p = a.points.trim().split(/[\s,]+/); let s = `M${p[0]} ${p[1]}`; for (let i = 2; i < p.length; i += 2) s += `L${p[i]} ${p[i + 1]}`; return tag === 'polygon' ? s + 'Z' : s }
    case 'rect': {
      const x = num(a.x || 0), y = num(a.y || 0), w = num(a.width), h = num(a.height), r = num(a.rx || 0)
      if (!r) return `M${x} ${y}h${w}v${h}h${-w}Z`
      return `M${x + r} ${y}h${w - 2 * r}a${r} ${r} 0 0 1 ${r} ${r}v${h - 2 * r}a${r} ${r} 0 0 1 ${-r} ${r}h${-(w - 2 * r)}a${r} ${r} 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a${r} ${r} 0 0 1 ${r} ${-r}Z`
    }
    case 'ellipse': { const cx = num(a.cx), cy = num(a.cy), rx = num(a.rx), ry = num(a.ry); return `M${cx - rx} ${cy}a${rx} ${ry} 0 1 0 ${2 * rx} 0a${rx} ${ry} 0 1 0 ${-2 * rx} 0` }
    default: throw new Error('unknown tag ' + tag)
  }
}

function load(n) {
  const text = fs.readFileSync(path.join(dir, n + '.mjs'), 'utf8')
  const m = text.match(/const __iconData = (\{[\s\S]*?\n\});/)
  if (m) return new Function('return ' + m[1])()
  const alias = text.match(/from '\.\/([\w-]+)\.mjs'/)
  if (alias) return load(alias[1])
  throw new Error('cannot read ' + n)
}

let body = ''
for (const n of names) {
  const data = load(n)
  const paths = data.node.map(([tag, a]) => toPath(tag, a))
  const args = paths.map(p => JSON.stringify(p)).join(', ')
  body += `    val ${camel(n)}: ImageVector by lazy { lucide("${camel(n)}", false, ${args}) }\n`
  if (FILLED.includes(n)) body += `    val ${camel(n)}Filled: ImageVector by lazy { lucide("${camel(n)}Filled", true, ${args}) }\n`
}

fs.writeFileSync(out, `// Generated from lucide-react ${'1.70.0'} (ISC license), copied with tools/lucide2kt.mjs (from VideoPlayer_Android).
// Regenerate: node tools/lucide2kt.mjs <lucide-react>/dist/esm/icons <this file>; the icon list is in the script.
package com.lokal.browser.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

private fun lucide(name: String, filled: Boolean, vararg paths: String): ImageVector {
    val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    for (p in paths) {
        b.addPath(
            pathData = addPathNodes(p),
            fill = if (filled) SolidColor(Color.Black) else null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
    return b.build()
}

/** Lucide icons drawn as strokes; tint them with Icon(tint = ...). */
object Lucide {
${body}}
`)
console.log('ok', names.length)
