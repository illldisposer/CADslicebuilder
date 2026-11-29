import { Canvas } from '@react-three/fiber'
import { OrbitControls, Grid } from '@react-three/drei'
import { STLLoader } from 'three/examples/jsm/loaders/STLLoader.js'
import { STLExporter } from 'three/examples/jsm/exporters/STLExporter.js'
import { useRef, useState } from 'react'
import * as THREE from 'three'
import { Brush, Evaluator, SUBTRACTION } from 'three-bvh-csg'

export default function App(){
  const [mesh, setMesh] = useState(null)
  const ref = useRef()
  const onLoad = e => {
    const file = e.target.files?.[0]
    if(!file) return
    const reader = new FileReader()
    reader.onload = ev => {
      const geom = new STLLoader().parse(ev.target.result)
      geom.computeVertexNormals()
      const m = new THREE.Mesh(geom, new THREE.MeshStandardMaterial({color:0xffa726, roughness:0.6}))
      setMesh(m)
    }
    reader.readAsArrayBuffer(file)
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
    const code = `// STL Workshop Export\n// Exported ${new Date().toISOString()}\nconst vertices = [];\n`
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
    const cutter = new Brush(new THREE.BoxGeometry(2,0.1,2))
    cutter.position.y = 0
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
        <input type="file" accept=".stl" onChange={onLoad}/>
        <button onClick={exportSTL}>STL Export</button>
        <button onClick={exportCode}>Code Export</button>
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
