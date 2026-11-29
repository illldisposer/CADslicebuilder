import express from 'express'
import multer from 'multer'
import cors from 'cors'
import { execFile } from 'child_process'
import { mkdtemp, readFile, rm } from 'fs/promises'
import { tmpdir } from 'os'
import { join } from 'path'

const SLICER = process.env.SLICER_BIN || 'prusa-slicer'
const PORT = process.env.PORT || 3000
const CONFIG = process.env.SLICER_CONFIG || ''

const app = express()
app.use(cors())
const upload = multer({ dest: tmpdir(), limits: { fileSize: 200 * 1024 * 1024 } })

app.get('/health', (_, res) => res.json({ ok: true, slicer: SLICER }))

app.post('/slice', upload.single('stl'), async (req, res) => {
  if (!req.file) return res.status(400).send('Missing stl')
  const lh = parseFloat(req.body.layerHeight) || 0.2
  const inf = Math.min(100, Math.max(0, parseFloat(req.body.infill) || 20))
  const dir = await mkdtemp(join(tmpdir(), 'slice-'))
  const stl = join(dir, 'model.stl')
  const out = join(dir, 'model.gcode')
  try {
    await import('fs/promises').then(f => f.rename(req.file.path, stl))
    const args = ['--export-gcode', '--layer-height', String(lh), '--fill-density', `${inf}%`, '--output', out]
    if (CONFIG) args.push('--load', CONFIG)
    args.push(stl)
    await new Promise((ok, fail) =>
      execFile(SLICER, args, { timeout: 10 * 60 * 1000, maxBuffer: 64 * 1024 * 1024 }, (err, _o, se) =>
        err ? fail(new Error(se || err.message)) : ok()))
    res.type('text/plain').send(await readFile(out, 'utf8'))
  } catch (e) {
    res.status(500).send('Slicing failed: ' + e.message)
  } finally {
    rm(dir, { recursive: true, force: true })
  }
})

app.listen(PORT, '0.0.0.0', () => console.log(`Slicer server on :${PORT} using ${SLICER}`))
