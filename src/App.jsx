import { Canvas } from '@react-three/fiber'
import { OrbitControls, Grid } from '@react-three/drei'
import { STLLoader } from 'three/examples/jsm/loaders/STLLoader.js'
import { STLExporter } from 'three/examples/jsm/exporters/STLExporter.js'
import { OBJLoader } from 'three/examples/jsm/loaders/OBJLoader.js'
import { ThreeMFLoader } from 'three/examples/jsm/loaders/3MFLoader.js'
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js'
import { useRef, useState } from 'react'
import * as THREE from 'three'
import { Brush, Evaluator, SUBTRACTION } from 'three-bvh-csg'

export default function App(){
  const [mesh, setMesh] = useState(null)
  const ref = useRef()
  const [cutAxis, setCutAxis] = useState('y')
  const [cutPos, setCutPos] = useState('0')
  const groupToGeometry = obj => {
    obj.updateMatrixWorld(true)
    const parts = []
    obj.traverse(c => {
      if(!c.isMesh) return
      let g = c.geometry.clone().applyMatrix4(c.matrixWorld)
      if(g.index) g = g.toNonIndexed()
      const out = new THREE.BufferGeometry()
      out.setAttribute('position', g.getAttribute('position'))
      parts.push(out)
    })
    if(!parts.length) throw new Error('Keine Geometrie gefunden')
    return parts.length === 1 ? parts[0] : mergeGeometries(parts)
  }
  const onLoad = e => {
    const file = e.target.files?.[0]
    if(!file) return
    const ext = file.name.split('.').pop().toLowerCase()
    const reader = new FileReader()
    reader.onload = ev => {
      try {
        let geom
        if(ext === 'obj') geom = groupToGeometry(new OBJLoader().parse(ev.target.result))
        else if(ext === '3mf') geom = groupToGeometry(new ThreeMFLoader().parse(ev.target.result))
        else geom = new STLLoader().parse(ev.target.result)
        geom.computeVertexNormals()
        const m = new THREE.Mesh(geom, new THREE.MeshStandardMaterial({color:0xffa726, roughness:0.6}))
        setMesh(m)
      } catch(err){ alert('Import failed: '+err.message) }
    }
    if(ext === 'obj') reader.readAsText(file)
    else reader.readAsArrayBuffer(file)
  }
  const exportSTL = () => {
    if(!ref.current) return
    const data = new STLExporter().parse(ref.current)
    const blob = new Blob([data], {type:'application/sla'})
    const a = document.createElement('a')
    a.href = URL.createObjectURL(blob)
    a.download = 'model.stl'
    a.click()
  }
  const [printerUrl, setPrinterUrl] = useState('')
  const [apiKey, setApiKey] = useState('')
  const [slicerUrl, setSlicerUrl] = useState('')
  const [layerHeight, setLayerHeight] = useState('0.2')
  const [infill, setInfill] = useState('20')
  const [gcodePreview, setGcodePreview] = useState('')
  const exportCode = () => {
    if(!ref.current) return
    const g = ref.current.geometry
    const pos = Array.from(g.getAttribute('position').array, v => +v.toFixed(5))
    const nrm = g.getAttribute('normal') ? Array.from(g.getAttribute('normal').array, v => +v.toFixed(5)) : []
    const code = `// STL Workshop Export\n// Exported ${new Date().toISOString()}\n// Triangles: ${pos.length/9}\nexport const vertices = ${JSON.stringify(pos)};\nexport const normals = ${JSON.stringify(nrm)};\n`
    const blob = new Blob([code], {type:'text/plain'})
    const a = document.createElement('a')
    a.href = URL.createObjectURL(blob)
    a.download = 'model.code.txt'
    a.click()
  }
  const cut = () => {
    if(!ref.current) return
    const mesh = ref.current
    const base = new Brush(mesh.geometry)
    base.updateMatrixWorld()
    mesh.geometry.computeBoundingBox()
    const bb = mesh.geometry.boundingBox
    const size = new THREE.Vector3(); bb.getSize(size)
    const big = Math.max(size.x, size.y, size.z) * 4 + 1
    const center = new THREE.Vector3(); bb.getCenter(center)
    const p = parseFloat(cutPos) || 0
    const cutter = new Brush(new THREE.BoxGeometry(big, big, big))
    cutter.position.copy(center)
    cutter.position[cutAxis] = p + big / 2
    cutter.updateMatrixWorld()
    try {
      const evaluator = new Evaluator()
      evaluator.attributes = ['position','normal']
      const result = evaluator.evaluate(base, cutter, SUBTRACTION)
      mesh.geometry.dispose()
      mesh.geometry = result.geometry
    } catch(e){ alert('Cut failed: '+e.message) }
  }
  const sliceAndPrint = async () => {
    if(!ref.current || !slicerUrl) return alert('Set slicer URL')
    const stl = new STLExporter().parse(ref.current)
    const fd = new FormData()
    fd.append('stl', new Blob([stl], {type:'application/sla'}), 'model.stl')
    fd.append('layerHeight', layerHeight)
    fd.append('infill', infill)
    const res = await fetch(`${slicerUrl.replace(/\/$/, '')}/slice`, {method:'POST', body:fd})
    if(!res.ok) return alert('Slicing failed')
    const gcode = await res.text()
    setGcodePreview(gcode.slice(0,500))
    if(printerUrl){
      await fetch(`${printerUrl.replace(/\/$/, '')}/api/files/local`, {
        method:'POST',
        headers:{'X-Api-Key': apiKey},
        body: (() => {const f=new FormData();f.append('file', new Blob([gcode], {type:'text/plain'}), 'model.gcode');return f})()
      })
      alert('Sliced and sent to printer')
    } else {
      const blob = new Blob([gcode], {type:'text/plain'})
      const a = document.createElement('a')
      a.href = URL.createObjectURL(blob)
      a.download = 'model.gcode'
      a.click()
    }
  }
  const sendToPrinter = async () => {
    if(!ref.current || !printerUrl) return alert('Set printer URL')
    const stl = new STLExporter().parse(ref.current)
    const blob = new Blob([stl], {type:'application/sla'})
    const fd = new FormData()
    fd.append('file', blob, 'model.stl')
    const res = await fetch(`${printerUrl.replace(/\/$/, '')}/api/files/local`, {
      method:'POST',
      headers:{'X-Api-Key': apiKey},
      body: fd
    })
    alert(res.ok ? 'Sent to printer' : 'Send failed')
  }
  return (
    <div style={{display:'flex',flexDirection:'column',height:'100%'}}>
      <div className="toolbar">
        <input type="file" accept=".stl,.obj,.3mf" onChange={onLoad}/>
        <button onClick={exportSTL}>STL Export</button>
        <button onClick={exportCode}>Code Export</button>
        <select value={cutAxis} onChange={e=>setCutAxis(e.target.value)}>
          <option value="x">X</option><option value="y">Y</option><option value="z">Z</option>
        </select>
        <input placeholder="Cut Pos" value={cutPos} onChange={e=>setCutPos(e.target.value)} style={{width:70}}/>
        <button onClick={cut}>Cut</button>
        <input placeholder="Slicer URL e.g. http://192.168.1.100:3000" value={slicerUrl} onChange={e=>setSlicerUrl(e.target.value)} style={{width:260}}/>
        <input placeholder="Layer Height" value={layerHeight} onChange={e=>setLayerHeight(e.target.value)} style={{width:80}}/>
        <input placeholder="Infill %" value={infill} onChange={e=>setInfill(e.target.value)} style={{width:80}}/>
        <button onClick={sliceAndPrint}>Slice & Print</button>
        <input placeholder="Printer URL e.g. http://192.168.1.100:5000" value={printerUrl} onChange={e=>setPrinterUrl(e.target.value)} style={{width:260}}/>
        <input placeholder="API Key" value={apiKey} onChange={e=>setApiKey(e.target.value)} style={{width:160}}/>
        <button onClick={sendToPrinter}>Send STL</button>
      </div>
      <div className="canvas" style={{flex:1,display:'flex'}}>
        <div style={{flex:1}}>
          <Canvas camera={{position:[2,2,2], fov:50}}>
            <ambientLight intensity={0.6}/>
            <directionalLight position={[5,5,5]} intensity={1}/>
            <Grid infiniteGrid fadeDistance={30}/>
            {mesh && <primitive object={mesh} ref={ref}/>}
            <OrbitControls/>
          </Canvas>
        </div>
        <div style={{width:400,background:'#111',padding:8,overflow:'auto',fontFamily:'monospace',fontSize:12}}>
          <div>G-Code Preview</div>
          <pre style={{whiteSpace:'pre-wrap'}}>{gcodePreview || 'No G-Code yet'}</pre>
        </div>
      </div>
    </div>
  )
}
