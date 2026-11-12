import { useEffect, useRef } from 'react';
import * as THREE from 'three';

/* Stylised 3D scene: the MKH team, the PM and the client around one table,
   planning a project. Built from primitives, lit in brand colours.
   Ported unchanged from the owner's Next.js landing (components/Scene3D.jsx); only TypeScript types were added. */
export default function Scene3D() {
  const mountRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const mount = mountRef.current;
    if (!mount) return;
    let renderer: THREE.WebGLRenderer;
    try {
      renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true });
    } catch { return; } // no WebGL: the hero simply shows no scene
    renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2));
    renderer.setSize(mount.clientWidth, mount.clientHeight);
    renderer.shadowMap.enabled = true;
    renderer.shadowMap.type = THREE.PCFSoftShadowMap;
    mount.appendChild(renderer.domElement);

    const scene = new THREE.Scene();
    scene.fog = new THREE.Fog(0x0b0b0d, 16, 30);
    const camera = new THREE.PerspectiveCamera(38, mount.clientWidth / mount.clientHeight, 0.1, 100);
    camera.position.set(7.6, 5.4, 9.4);

    scene.add(new THREE.AmbientLight(0xffffff, 0.55));
    const key = new THREE.DirectionalLight(0xffffff, 1.6);
    key.position.set(5, 9, 4); key.castShadow = true;
    key.shadow.mapSize.set(1024, 1024);
    scene.add(key);
    const redGlow = new THREE.PointLight(0xa11d20, 60, 22); redGlow.position.set(-4.5, 3.4, -2.5); scene.add(redGlow);
    const cool = new THREE.PointLight(0x4a6cff, 18, 20); cool.position.set(5.5, 2.4, 3.5); scene.add(cool);

    const world = new THREE.Group(); scene.add(world);
    const M = (c: number, r = 0.55, m = 0.25) => new THREE.MeshStandardMaterial({ color: c, roughness: r, metalness: m });

    /* floor + rings */
    const floor = new THREE.Mesh(new THREE.CircleGeometry(9.5, 64), M(0x0e0e11, 0.95, 0));
    floor.rotation.x = -Math.PI / 2; floor.receiveShadow = true; world.add(floor);
    [3.4, 4.3, 5.2].forEach((r, i) => {
      const ring = new THREE.Mesh(new THREE.TorusGeometry(r, 0.02, 8, 90), new THREE.MeshBasicMaterial({ color: 0xa11d20, transparent: true, opacity: 0.34 - i * 0.09 }));
      ring.rotation.x = Math.PI / 2; ring.position.y = 0.015; world.add(ring);
    });

    /* table */
    const table = new THREE.Group();
    const top = new THREE.Mesh(new THREE.BoxGeometry(5.9, 0.18, 2.7), M(0x1a1a20, 0.35, 0.45));
    top.position.y = 1.06; top.castShadow = true; top.receiveShadow = true; table.add(top);
    ([[-2.7, -1.15], [2.7, -1.15], [-2.7, 1.15], [2.7, 1.15]] as [number, number][]).forEach(([x, z]) => {
      const leg = new THREE.Mesh(new THREE.CylinderGeometry(0.06, 0.06, 1.02, 10), M(0x2a2a30, 0.4, 0.6));
      leg.position.set(x, 0.51, z); table.add(leg);
    });
    world.add(table);

    /* laptops */
    function laptop(x: number, z: number, ry: number) {
      const g = new THREE.Group();
      const base = new THREE.Mesh(new THREE.BoxGeometry(0.78, 0.045, 0.52), M(0x30303a, 0.4, 0.6));
      base.position.y = 1.17; g.add(base);
      const scr = new THREE.Mesh(new THREE.BoxGeometry(0.78, 0.5, 0.03),
        new THREE.MeshStandardMaterial({ color: 0x101018, emissive: 0x8fb0ff, emissiveIntensity: 0.5, roughness: 0.3 }));
      scr.position.set(0, 1.42, -0.25); scr.rotation.x = -0.22; g.add(scr);
      g.position.set(x, 0, z); g.rotation.y = ry; world.add(g);
    }
    laptop(-1.7, 0.78, Math.PI); laptop(0.1, 0.82, Math.PI); laptop(1.8, -0.78, 0); laptop(-0.9, -0.8, 0);

    /* people: capsule body + sphere head + chair */
    const people: THREE.Group[] = [];
    function person({ x, z, ry, suit, skin, pm = false }: { x: number; z: number; ry: number; suit: number; skin: number; pm?: boolean }) {
      const g = new THREE.Group();
      const chairM = M(0x232329, 0.6, 0.3);
      const seat = new THREE.Mesh(new THREE.BoxGeometry(0.78, 0.09, 0.72), chairM); seat.position.y = 0.78; g.add(seat);
      const back = new THREE.Mesh(new THREE.BoxGeometry(0.78, 0.95, 0.09), chairM);
      back.position.set(0, 1.28, -0.36); g.add(back);
      const body = new THREE.Mesh(new THREE.CapsuleGeometry(0.335, 0.52, 6, 16), M(suit, 0.75, 0.05));
      body.position.y = 1.32; body.castShadow = true; g.add(body);
      const head = new THREE.Mesh(new THREE.SphereGeometry(0.255, 24, 20), M(skin, 0.65, 0));
      head.position.y = 2.06; head.castShadow = true; g.add(head);
      if (pm) { // red tie stripe for the PM
        const tie = new THREE.Mesh(new THREE.BoxGeometry(0.09, 0.42, 0.02), M(0xa11d20, 0.5, 0.2));
        tie.position.set(0, 1.42, 0.335); g.add(tie);
      }
      g.position.set(x, 0, z); g.rotation.y = ry;
      g.userData.phase = Math.random() * Math.PI * 2;
      world.add(g); people.push(g); return g;
    }
    person({ x: -2.05, z: 1.95, ry: Math.PI, suit: 0x2e2e36, skin: 0xc68863 });            // employee
    person({ x: -0.15, z: 2.0,  ry: Math.PI, suit: 0x3d3d47, skin: 0xa06a42 });            // employee
    person({ x: 1.85,  z: 1.95, ry: Math.PI, suit: 0xe9e9ee, skin: 0xd9a077 });            // the client
    person({ x: -1.15, z: -1.98, ry: 0,      suit: 0x23232b, skin: 0x8a5636 });            // employee
    person({ x: 1.35,  z: -1.95, ry: 0,      suit: 0x35353f, skin: 0xcaa07e });            // designer
    const pmFig = person({ x: 3.6, z: 0, ry: -Math.PI / 2, suit: 0x17171c, skin: 0xb57e57, pm: true }); // PM at the head

    /* presentation screen with a growth chart (canvas texture) */
    function chartTexture() {
      const c = document.createElement('canvas'); c.width = 512; c.height = 300;
      const x = c.getContext('2d')!;
      x.fillStyle = '#0d1220'; x.fillRect(0, 0, 512, 300);
      x.strokeStyle = 'rgba(255,255,255,.08)'; for (let i = 1; i < 6; i++) { x.beginPath(); x.moveTo(0, i * 50); x.lineTo(512, i * 50); x.stroke(); }
      const bars = [70, 105, 92, 140, 178, 226];
      bars.forEach((h, i) => { x.fillStyle = i === 5 ? '#A11D20' : '#31456f'; x.fillRect(46 + i * 52, 262 - h, 32, h); });
      x.strokeStyle = '#5b8cff'; x.lineWidth = 5; x.beginPath();
      ([[40, 200], [130, 168], [220, 182], [310, 128], [400, 100], [486, 52]] as [number, number][]).forEach(([a, b], i) => i ? x.lineTo(a, b) : x.moveTo(a, b)); x.stroke();
      x.fillStyle = '#fff'; x.font = '700 25px Arial'; x.fillText('GROWTH PLAN', 30, 42);
      x.fillStyle = '#ff6b6e'; x.font = '700 19px Arial'; x.fillText('ROAS 11.62', 372, 42);
      const t = new THREE.CanvasTexture(c); t.anisotropy = 4; return t;
    }
    const screen = new THREE.Mesh(new THREE.PlaneGeometry(3.5, 2.05),
      new THREE.MeshStandardMaterial({ map: chartTexture(), emissive: 0xffffff, emissiveIntensity: 0.32, emissiveMap: chartTexture(), roughness: 0.4 }));
    screen.position.set(-3.9, 2.2, -2.6); screen.rotation.y = 0.62; world.add(screen);
    const sframe = new THREE.Mesh(new THREE.BoxGeometry(3.66, 2.2, 0.07), M(0x1c1c22, 0.4, 0.5));
    sframe.position.copy(screen.position).z -= 0.05; sframe.rotation.y = 0.62; world.add(sframe);

    /* floating KPI cards */
    function cardTexture(big: string, small: string, accent: string) {
      const c = document.createElement('canvas'); c.width = 320; c.height = 180;
      const x = c.getContext('2d')!;
      x.fillStyle = '#12141c'; x.fillRect(0, 0, 320, 180);
      x.fillStyle = accent; x.fillRect(0, 0, 10, 180);
      x.fillStyle = '#fff'; x.font = '700 52px Arial'; x.fillText(big, 34, 88);
      x.fillStyle = '#9aa4bf'; x.font = '600 25px Arial'; x.fillText(small, 34, 132);
      return new THREE.CanvasTexture(c);
    }
    const cards: THREE.Mesh[] = [];
    ([['+312', 'LEADS THIS MONTH', '#A11D20', -3.4, 3.3, 1.8], ['11.62', 'PURCHASE ROAS', '#5b8cff', 3.9, 3.7, -1.6], ['LOCKED', 'PRICE - APPROVED', '#2fbf71', 0.4, 4.15, -3.4]] as [string, string, string, number, number, number][]).forEach(([b, s, a, px, py, pz]) => {
      const m = new THREE.Mesh(new THREE.PlaneGeometry(1.65, 0.93),
        new THREE.MeshStandardMaterial({ map: cardTexture(b, s, a), transparent: true, roughness: 0.35, side: THREE.DoubleSide }));
      m.position.set(px, py, pz); m.userData = { y: py, ph: Math.random() * 6 }; world.add(m); cards.push(m);
    });

    /* the target, floating above the table */
    const target = new THREE.Group();
    [[0.95, 0.05], [0.64, 0.045], [0.33, 0.04]].forEach(([r, tube]) => {
      const t = new THREE.Mesh(new THREE.TorusGeometry(r, tube, 12, 60),
        new THREE.MeshStandardMaterial({ color: 0xa11d20, emissive: 0xa11d20, emissiveIntensity: 0.55, roughness: 0.3 }));
      t.rotation.x = Math.PI / 2; target.add(t);
    });
    const dot = new THREE.Mesh(new THREE.SphereGeometry(0.09, 14, 12), new THREE.MeshBasicMaterial({ color: 0xff4046 }));
    target.add(dot); target.position.set(0, 3.35, 0); world.add(target);

    /* particles */
    const pGeo = new THREE.BufferGeometry(); const pos = new Float32Array(140 * 3);
    for (let i = 0; i < 140; i++) {
      const r = 4.6 + Math.random() * 5.2, th = Math.random() * Math.PI * 2, ph = Math.random() * Math.PI;
      pos[i * 3] = r * Math.sin(ph) * Math.cos(th); pos[i * 3 + 1] = Math.abs(r * Math.cos(ph)) * 0.7 + 0.3; pos[i * 3 + 2] = r * Math.sin(ph) * Math.sin(th);
    }
    pGeo.setAttribute('position', new THREE.BufferAttribute(pos, 3));
    const particles = new THREE.Points(pGeo, new THREE.PointsMaterial({ color: 0xff5a5f, size: 0.05, transparent: true, opacity: 0.65 }));
    world.add(particles);

    /* interaction + loop */
    let mx = 0, my = 0, tx = 0, ty = 0;
    const onMove = (e: PointerEvent) => { tx = (e.clientX / window.innerWidth - 0.5) * 2; ty = (e.clientY / window.innerHeight - 0.5) * 2; };
    window.addEventListener('pointermove', onMove);
    const clock = new THREE.Clock(); let raf = 0;
    const tick = () => {
      const t = clock.getElapsedTime();
      mx += (tx - mx) * 0.045; my += (ty - my) * 0.045;
      world.rotation.y = Math.sin(t * 0.07) * 0.1 + mx * 0.34;
      world.rotation.x = my * 0.05;
      camera.position.y = 5.4 + Math.sin(t * 0.4) * 0.16 - my * 0.35;
      camera.lookAt(0, 1.05, 0);
      people.forEach((p) => { p.position.y = Math.sin(t * 1.5 + p.userData.phase) * 0.028; if (p === pmFig) p.rotation.y = -Math.PI / 2 + Math.sin(t * 0.6) * 0.13; });
      cards.forEach((c) => { c.position.y = c.userData.y + Math.sin(t * 1.1 + c.userData.ph) * 0.13; c.lookAt(camera.position); });
      target.rotation.z = t * 0.25; target.position.y = 3.35 + Math.sin(t * 0.9) * 0.08;
      particles.rotation.y = t * 0.02;
      renderer.render(scene, camera);
      raf = requestAnimationFrame(tick);
    };
    tick();

    const onResize = () => {
      const w = mount.clientWidth, h = mount.clientHeight;
      camera.aspect = w / h; camera.updateProjectionMatrix(); renderer.setSize(w, h);
    };
    window.addEventListener('resize', onResize);
    return () => {
      cancelAnimationFrame(raf); window.removeEventListener('pointermove', onMove); window.removeEventListener('resize', onResize);
      renderer.dispose(); if (renderer.domElement.parentNode === mount) mount.removeChild(renderer.domElement);
      scene.traverse((o) => {
        const mesh = o as THREE.Mesh;
        if (mesh.geometry) mesh.geometry.dispose();
        if (mesh.material) { (Array.isArray(mesh.material) ? mesh.material : [mesh.material]).forEach((m) => { const mm = m as THREE.MeshStandardMaterial; if (mm.map) mm.map.dispose(); mm.dispose(); }); }
      });
    };
  }, []);

  return <div ref={mountRef} style={{ width: '100%', height: '100%' }} aria-label="3D scene of the MKH team planning with a client" />;
}
