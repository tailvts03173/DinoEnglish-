/**
 * Dino English - Interactive 3D Scenes (three.js r186)
 * - #hero-3d : Studio-lit 3D Dino mascot on a floating meadow diorama,
 *              holding an open ABC book, wearing star headphones,
 *              surrounded by beveled 3D letter blocks, gold stars & OrbitControls.
 * - #cta-3d  : Layered 3D beveled blocks, stars & rings with depth fog & parallax.
 * Falls back cleanly to the static 2D mascot image when WebGL is unavailable.
 */
import * as THREE from 'three';
import { OrbitControls } from 'three/addons/controls/OrbitControls.js';
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js';
import { RoundedBoxGeometry } from 'three/addons/geometries/RoundedBoxGeometry.js';

const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

/* ---------- Core Stage & Lighting ---------- */

function createStage(container, {
    fov = 34,
    camPos = [0.6, 2.3, 8.2],
    lookAt = [0, 1.3, 0],
    shadows = false,
    envIntensity = 0.65,
    exposure = 1.05,
} = {}) {
    let renderer;
    try {
        renderer = new THREE.WebGLRenderer({
            antialias: true,
            alpha: true,
            powerPreference: 'high-performance',
        });
    } catch {
        return null;
    }

    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = exposure;
    renderer.setClearColor(0x000000, 0);

    if (shadows) {
        renderer.shadowMap.enabled = true;
        renderer.shadowMap.type = THREE.PCFShadowMap;
    }

    renderer.domElement.classList.add('three-canvas');
    container.appendChild(renderer.domElement);

    const scene = new THREE.Scene();
    const pmrem = new THREE.PMREMGenerator(renderer);
    const room = new RoomEnvironment();
    const envTex = pmrem.fromScene(room, 0.04).texture;
    scene.environment = envTex;
    scene.environmentIntensity = envIntensity;
    room.dispose();
    pmrem.dispose();

    const camera = new THREE.PerspectiveCamera(fov, 1, 0.1, 100);
    camera.position.set(...camPos);
    camera.lookAt(...lookAt);

    const resize = () => {
        const w = container.clientWidth || 1;
        const h = container.clientHeight || 1;
        renderer.setSize(w, h, false);
        camera.aspect = w / h;
        camera.updateProjectionMatrix();
        renderer.render(scene, camera);
    };
    new ResizeObserver(resize).observe(container);
    resize();

    let visible = true;
    new IntersectionObserver(([entry]) => {
        visible = entry.isIntersecting;
    }).observe(container);

    const timer = new THREE.Timer();
    timer.connect(document);

    const updaters = [];
    renderer.setAnimationLoop(() => {
        timer.update();
        if (!visible || document.hidden) return;
        const dt = Math.min(timer.getDelta(), 0.05);
        const t = timer.getElapsed();
        for (let i = 0; i < updaters.length; i++) {
            updaters[i](t, dt);
        }
        renderer.render(scene, camera);
    });

    return { renderer, scene, camera, onFrame: fn => updaters.push(fn) };
}

/* ---------- Procedural Textures & Custom Geometries ---------- */

function makeCanvasTexture(size, drawFn, { srgb = true, anisotropy = 4 } = {}) {
    const canvas = document.createElement('canvas');
    canvas.width = canvas.height = size;
    const ctx = canvas.getContext('2d');
    drawFn(ctx, size);
    const tex = new THREE.CanvasTexture(canvas);
    if (srgb) tex.colorSpace = THREE.SRGBColorSpace;
    tex.anisotropy = anisotropy;
    return tex;
}

function createLetterTextures(text, bgHex, fgHex = '#ffffff') {
    const colorMap = makeCanvasTexture(256, (ctx, s) => {
        const base = new THREE.Color(bgHex);
        const lighter = base.clone().lerp(new THREE.Color(0xffffff), 0.22);
        const darker = base.clone().lerp(new THREE.Color(0x0f172a), 0.16);

        const grad = ctx.createLinearGradient(0, 0, s, s);
        grad.addColorStop(0, '#' + lighter.getHexString());
        grad.addColorStop(0.55, '#' + base.getHexString());
        grad.addColorStop(1, '#' + darker.getHexString());
        ctx.fillStyle = grad;
        ctx.fillRect(0, 0, s, s);

        // Inner raised tile frame
        ctx.fillStyle = 'rgba(255, 255, 255, 0.13)';
        ctx.beginPath();
        ctx.roundRect(22, 22, s - 44, s - 44, 34);
        ctx.fill();

        ctx.strokeStyle = 'rgba(255, 255, 255, 0.65)';
        ctx.lineWidth = 10;
        ctx.beginPath();
        ctx.roundRect(20, 20, s - 40, s - 40, 34);
        ctx.stroke();

        // Crisp embossed label
        ctx.font = `800 ${text.length > 1 ? 104 : 146}px "Baloo 2", "Nunito", sans-serif`;
        ctx.textAlign = 'center';
        ctx.textBaseline = 'middle';
        ctx.fillStyle = 'rgba(15, 23, 42, 0.22)';
        ctx.fillText(text, s / 2 + 3, s / 2 + 10);
        ctx.fillStyle = fgHex;
        ctx.fillText(text, s / 2, s / 2 + 4);
    });

    const bumpMap = makeCanvasTexture(256, (ctx, s) => {
        ctx.fillStyle = '#808080';
        ctx.fillRect(0, 0, s, s);
        ctx.strokeStyle = '#ffffff';
        ctx.lineWidth = 12;
        ctx.beginPath();
        ctx.roundRect(20, 20, s - 40, s - 40, 34);
        ctx.stroke();
        ctx.fillStyle = '#ededed';
        ctx.font = `800 ${text.length > 1 ? 104 : 146}px "Baloo 2", "Nunito", sans-serif`;
        ctx.textAlign = 'center';
        ctx.textBaseline = 'middle';
        ctx.fillText(text, s / 2, s / 2 + 4);
    }, { srgb: false });

    return { colorMap, bumpMap };
}

function createStarGeometry(outerR = 0.24, innerR = 0.11, depth = 0.08, bevel = 0.03) {
    const shape = new THREE.Shape();
    const spikes = 5;
    for (let i = 0; i < spikes * 2; i++) {
        const r = i % 2 === 0 ? outerR : innerR;
        const a = (i / (spikes * 2)) * Math.PI * 2 - Math.PI / 2;
        const x = Math.cos(a) * r;
        const y = Math.sin(a) * r;
        if (i === 0) shape.moveTo(x, y);
        else shape.lineTo(x, y);
    }
    shape.closePath();

    const geo = new THREE.ExtrudeGeometry(shape, {
        depth,
        bevelEnabled: true,
        bevelThickness: bevel,
        bevelSize: bevel,
        bevelSegments: 3,
        curveSegments: 8,
    });
    geo.center();
    return geo;
}

function createTaperedTubeGeometry(curve, tubularSegments, radialSegments, radiusFn) {
    const frames = curve.computeFrenetFrames(tubularSegments, false);
    const positions = [];
    const normals = [];
    const uvs = [];
    const indices = [];

    const p = new THREE.Vector3();
    const normal = new THREE.Vector3();
    const vertex = new THREE.Vector3();

    for (let i = 0; i <= tubularSegments; i++) {
        const u = i / tubularSegments;
        curve.getPointAt(u, p);
        const N = frames.normals[i];
        const B = frames.binormals[i];
        const r = radiusFn(u);

        for (let j = 0; j <= radialSegments; j++) {
            const v = (j / radialSegments) * Math.PI * 2;
            const sin = Math.sin(v);
            const cos = -Math.cos(v);

            normal.x = cos * N.x + sin * B.x;
            normal.y = cos * N.y + sin * B.y;
            normal.z = cos * N.z + sin * B.z;
            normal.normalize();

            vertex.x = p.x + r * normal.x;
            vertex.y = p.y + r * normal.y;
            vertex.z = p.z + r * normal.z;

            positions.push(vertex.x, vertex.y, vertex.z);
            normals.push(normal.x, normal.y, normal.z);
            uvs.push(u, j / radialSegments);
        }
    }

    for (let j = 1; j <= tubularSegments; j++) {
        for (let i = 1; i <= radialSegments; i++) {
            const a = (radialSegments + 1) * (j - 1) + (i - 1);
            const b = (radialSegments + 1) * j + (i - 1);
            const c = (radialSegments + 1) * j + i;
            const d = (radialSegments + 1) * (j - 1) + i;
            indices.push(a, b, d, b, c, d);
        }
    }

    const geo = new THREE.BufferGeometry();
    geo.setIndex(indices);
    geo.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
    geo.setAttribute('normal', new THREE.Float32BufferAttribute(normals, 3));
    geo.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
    geo.computeVertexNormals();
    return geo;
}

function createTeardropCrestGeometry(radius = 0.2, height = 0.34) {
    const pts = [];
    const steps = 16;
    for (let i = 0; i <= steps; i++) {
        const t = i / steps;
        const y = t * height;
        const r = Math.sin(t * Math.PI) * radius * (1 - 0.32 * t);
        pts.push(new THREE.Vector2(Math.max(0.001, r), y));
    }
    const geo = new THREE.LatheGeometry(pts, 24);
    geo.scale(0.65, 1, 1.15);
    geo.computeVertexNormals();
    return geo;
}

function createGlowTexture() {
    return makeCanvasTexture(128, (ctx, s) => {
        const grad = ctx.createRadialGradient(s / 2, s / 2, 2, s / 2, s / 2, s / 2);
        grad.addColorStop(0, 'rgba(255, 255, 255, 1)');
        grad.addColorStop(0.35, 'rgba(254, 240, 138, 0.85)');
        grad.addColorStop(0.75, 'rgba(134, 239, 172, 0.22)');
        grad.addColorStop(1, 'rgba(134, 239, 172, 0)');
        ctx.fillStyle = grad;
        ctx.fillRect(0, 0, s, s);
    });
}

function createPawBookCoverTexture() {
    return makeCanvasTexture(256, (ctx, s) => {
        const grad = ctx.createLinearGradient(0, 0, s, s);
        grad.addColorStop(0, '#22c55e');
        grad.addColorStop(1, '#15803d');
        ctx.fillStyle = grad;
        ctx.fillRect(0, 0, s, s);

        ctx.strokeStyle = 'rgba(255, 255, 255, 0.3)';
        ctx.lineWidth = 8;
        ctx.strokeRect(18, 18, s - 36, s - 36);

        // White paw emblem matching dino-logo.png
        ctx.fillStyle = '#ffffff';
        ctx.beginPath();
        ctx.ellipse(s / 2, s * 0.58, 34, 28, 0, 0, Math.PI * 2);
        ctx.fill();
        const toes = [
            [-34, -28, -0.3],
            [-12, -44, -0.1],
            [12, -44, 0.1],
            [34, -28, 0.3],
        ];
        toes.forEach(([ox, oy, rot]) => {
            ctx.beginPath();
            ctx.ellipse(s / 2 + ox, s * 0.58 + oy, 11, 15, rot, 0, Math.PI * 2);
            ctx.fill();
        });
    });
}

function createBookPagesTexture(side = 'left') {
    return makeCanvasTexture(256, (ctx, s) => {
        ctx.fillStyle = '#fefce8';
        ctx.fillRect(0, 0, s, s);

        // Subtle inner gutter shading
        const gutter = side === 'left'
            ? ctx.createLinearGradient(s - 48, 0, s, 0)
            : ctx.createLinearGradient(0, 0, 48, 0);
        if (side === 'left') {
            gutter.addColorStop(0, 'rgba(0,0,0,0)');
            gutter.addColorStop(1, 'rgba(15,23,42,0.14)');
        } else {
            gutter.addColorStop(0, 'rgba(15,23,42,0.14)');
            gutter.addColorStop(1, 'rgba(0,0,0,0)');
        }
        ctx.fillStyle = gutter;
        ctx.fillRect(0, 0, s, s);

        if (side === 'left') {
            ctx.font = '800 58px "Baloo 2", "Nunito", sans-serif';
            ctx.textAlign = 'center';
            ctx.fillStyle = '#f97316';
            ctx.fillText('A', 72, 92);
            ctx.fillStyle = '#22c55e';
            ctx.fillText('B', 132, 92);
            ctx.fillStyle = '#3b82f6';
            ctx.fillText('C', 102, 152);

            ctx.fillStyle = '#cbd5e1';
            ctx.fillRect(42, 184, 156, 10);
            ctx.fillRect(42, 206, 128, 10);
        } else {
            ctx.fillStyle = '#22c55e';
            ctx.beginPath();
            ctx.roundRect(42, 46, 172, 46, 12);
            ctx.fill();
            ctx.fillStyle = '#ffffff';
            ctx.font = '800 28px "Baloo 2", "Nunito", sans-serif';
            ctx.textAlign = 'center';
            ctx.fillText('ENGLISH', 128, 78);

            ctx.fillStyle = '#94a3b8';
            [118, 144, 170, 196].forEach((y, idx) => {
                ctx.fillRect(42, y, idx === 3 ? 116 : 170, 11);
            });
        }
    });
}

function createBellyTexture() {
    return makeCanvasTexture(256, (ctx, s) => {
        const grad = ctx.createLinearGradient(0, 0, 0, s);
        grad.addColorStop(0, '#dcfce7');
        grad.addColorStop(0.5, '#f0fdf4');
        grad.addColorStop(1, '#bbf7d0');
        ctx.fillStyle = grad;
        ctx.fillRect(0, 0, s, s);

        ctx.strokeStyle = 'rgba(22, 163, 74, 0.16)';
        ctx.lineWidth = 6;
        [0.34, 0.48, 0.62, 0.76].forEach(frac => {
            ctx.beginPath();
            ctx.moveTo(0, s * frac);
            ctx.lineTo(s, s * frac);
            ctx.stroke();
        });
    });
}

function createGrassTexture() {
    const colorMap = makeCanvasTexture(256, (ctx, s) => {
        const grad = ctx.createRadialGradient(s / 2, s / 2, 10, s / 2, s / 2, s * 0.58);
        grad.addColorStop(0, '#86efac');
        grad.addColorStop(0.55, '#4ade80');
        grad.addColorStop(1, '#22c55e');
        ctx.fillStyle = grad;
        ctx.fillRect(0, 0, s, s);

        for (let i = 0; i < 180; i++) {
            const x = Math.random() * s;
            const y = Math.random() * s;
            const r = 1.5 + Math.random() * 4;
            ctx.fillStyle = i % 2 === 0 ? 'rgba(255,255,255,0.12)' : 'rgba(21,128,61,0.14)';
            ctx.beginPath();
            ctx.arc(x, y, r, 0, Math.PI * 2);
            ctx.fill();
        }
    });

    const bumpMap = makeCanvasTexture(256, (ctx, s) => {
        ctx.fillStyle = '#808080';
        ctx.fillRect(0, 0, s, s);
        for (let i = 0; i < 240; i++) {
            ctx.fillStyle = i % 2 === 0 ? '#9c9c9c' : '#686868';
            ctx.beginPath();
            ctx.arc(Math.random() * s, Math.random() * s, 1.5 + Math.random() * 3, 0, Math.PI * 2);
            ctx.fill();
        }
    }, { srgb: false });

    return { colorMap, bumpMap };
}

/* ---------- 3D Floating Meadow Diorama Island ---------- */

function buildDioramaIsland(starGeo) {
    const island = new THREE.Group();
    const { colorMap: grassMap, bumpMap: grassBump } = createGrassTexture();

    // Sculpted lush grassy turf top (surface sits right at y = 0)
    const grassProfile = [
        new THREE.Vector2(0.0, 0.0),
        new THREE.Vector2(1.45, 0.0),
        new THREE.Vector2(2.05, -0.02),
        new THREE.Vector2(2.36, -0.09),
        new THREE.Vector2(2.42, -0.18),
        new THREE.Vector2(2.33, -0.27),
        new THREE.Vector2(2.15, -0.29),
        new THREE.Vector2(0.0, -0.29),
    ];
    const grassGeo = new THREE.LatheGeometry(grassProfile, 48);
    const grassMat = new THREE.MeshPhysicalMaterial({
        map: grassMap,
        bumpMap: grassBump,
        bumpScale: 0.015,
        roughness: 0.68,
        sheen: 0.45,
        sheenColor: 0xdcfce7,
        sheenRoughness: 0.75,
    });
    const grassMesh = new THREE.Mesh(grassGeo, grassMat);
    grassMesh.receiveShadow = true;
    grassMesh.castShadow = true;
    island.add(grassMesh);

    // Tapered warm terracotta-earth underside with crisp 3D depth
    const earthProfile = [
        new THREE.Vector2(0.0, -0.25),
        new THREE.Vector2(2.18, -0.26),
        new THREE.Vector2(2.04, -0.48),
        new THREE.Vector2(1.52, -0.78),
        new THREE.Vector2(0.8, -1.0),
        new THREE.Vector2(0.0, -1.08),
    ];
    const earthGeo = new THREE.LatheGeometry(earthProfile, 36);
    const earthMat = new THREE.MeshStandardMaterial({
        color: 0xc2956e,
        roughness: 0.78,
        metalness: 0.05,
    });
    const earthMesh = new THREE.Mesh(earthGeo, earthMat);
    earthMesh.castShadow = true;
    earthMesh.receiveShadow = true;
    island.add(earthMesh);

    // Subtle stone rim ring
    const rimMesh = new THREE.Mesh(
        new THREE.TorusGeometry(2.18, 0.085, 14, 48),
        new THREE.MeshStandardMaterial({ color: 0xfef3c7, roughness: 0.62 })
    );
    rimMesh.rotation.x = Math.PI / 2;
    rimMesh.position.y = -0.28;
    rimMesh.receiveShadow = true;
    island.add(rimMesh);

    // Soft contact shadow decal right on top of the grass under Dino
    const contactTex = makeCanvasTexture(128, (ctx, s) => {
        const g = ctx.createRadialGradient(s / 2, s / 2, 6, s / 2, s / 2, s / 2);
        g.addColorStop(0, 'rgba(15, 83, 45, 0.34)');
        g.addColorStop(0.55, 'rgba(15, 83, 45, 0.14)');
        g.addColorStop(1, 'rgba(15, 83, 45, 0)');
        ctx.fillStyle = g;
        ctx.fillRect(0, 0, s, s);
    });
    const contactShadow = new THREE.Mesh(
        new THREE.PlaneGeometry(2.1, 1.9),
        new THREE.MeshBasicMaterial({ map: contactTex, transparent: true, depthWrite: false })
    );
    contactShadow.rotation.x = -Math.PI / 2;
    contactShadow.position.set(0, 0.005, -0.05);
    island.add(contactShadow);
    island.userData.contactShadow = contactShadow;

    // Miniature book stack + graduation cap on the left edge
    const propGroup = new THREE.Group();
    propGroup.position.set(-1.38, 0, 0.62);
    propGroup.rotation.y = 0.45;
    island.add(propGroup);

    const addMiniBook = (w, h, d, y, rotY, coverColor) => {
        const book = new THREE.Group();
        book.position.y = y;
        book.rotation.y = rotY;
        const cover = new THREE.Mesh(
            new RoundedBoxGeometry(w, h, d, 3, 0.025),
            new THREE.MeshPhysicalMaterial({ color: coverColor, roughness: 0.38, clearcoat: 0.3 })
        );
        cover.castShadow = true;
        cover.receiveShadow = true;
        const pages = new THREE.Mesh(
            new RoundedBoxGeometry(w * 0.9, h * 0.72, d * 0.92, 2, 0.015),
            new THREE.MeshStandardMaterial({ color: 0xfefce8, roughness: 0.8 })
        );
        pages.position.x = 0.03;
        book.add(cover, pages);
        propGroup.add(book);
    };

    addMiniBook(0.76, 0.14, 0.56, 0.07, 0.08, 0x3b82f6);
    addMiniBook(0.66, 0.12, 0.48, 0.2, -0.18, 0xf97316);

    // Miniature graduation cap sitting on top of the stacked books (nod to dino-logo.png)
    const cap = new THREE.Group();
    cap.position.set(0.02, 0.28, 0);
    cap.rotation.set(0.05, 0.35, -0.06);
    const capCrown = new THREE.Mesh(
        new THREE.CylinderGeometry(0.18, 0.22, 0.12, 20),
        new THREE.MeshStandardMaterial({ color: 0x15803d, roughness: 0.45 })
    );
    capCrown.position.y = 0.06;
    capCrown.castShadow = true;
    const capBoard = new THREE.Mesh(
        new RoundedBoxGeometry(0.46, 0.035, 0.46, 2, 0.012),
        new THREE.MeshPhysicalMaterial({ color: 0x166534, roughness: 0.35, clearcoat: 0.25 })
    );
    capBoard.position.y = 0.13;
    capBoard.rotation.y = Math.PI / 4;
    capBoard.castShadow = true;
    const goldMat = new THREE.MeshPhysicalMaterial({
        color: 0xfacc15,
        metalness: 0.4,
        roughness: 0.25,
        clearcoat: 0.8,
    });
    const capButton = new THREE.Mesh(new THREE.SphereGeometry(0.035, 12, 10), goldMat);
    capButton.position.y = 0.155;
    const tasselCord = new THREE.Mesh(new THREE.CylinderGeometry(0.01, 0.01, 0.2, 8), goldMat);
    tasselCord.position.set(0.24, 0.06, 0.14);
    tasselCord.rotation.z = 0.32;
    const tasselTip = new THREE.Mesh(new THREE.ConeGeometry(0.035, 0.08, 10), goldMat);
    tasselTip.position.set(0.28, -0.04, 0.14);
    cap.add(capCrown, capBoard, capButton, tasselCord, tasselTip);
    propGroup.add(cap);

    // Cute 3D pebbles & meadow flowers on the right side
    const pebbleMat = new THREE.MeshStandardMaterial({ color: 0xe2e8f0, roughness: 0.72 });
    const pebbleGeo = new THREE.DodecahedronGeometry(0.14, 1);
    [
        [1.48, 0.03, 0.48, [1.2, 0.5, 0.9]],
        [1.68, 0.02, 0.24, [0.75, 0.45, 0.7]],
        [-1.12, 0.02, -1.18, [0.95, 0.48, 0.85]],
    ].forEach(([x, y, z, s]) => {
        const p = new THREE.Mesh(pebbleGeo, pebbleMat);
        p.position.set(x, y, z);
        p.scale.set(...s);
        p.castShadow = true;
        p.receiveShadow = true;
        island.add(p);
    });

    const stemMat = new THREE.MeshStandardMaterial({ color: 0x15803d, roughness: 0.65 });
    const petalMat = new THREE.MeshStandardMaterial({ color: 0xffffff, roughness: 0.4 });
    const centerMat = new THREE.MeshStandardMaterial({ color: 0xfacc15, roughness: 0.35 });
    const petalGeo = new THREE.SphereGeometry(0.042, 10, 8);
    petalGeo.scale(1.3, 0.45, 0.75);

    const addFlower = (x, z, scale = 1, tilt = 0.15) => {
        const f = new THREE.Group();
        f.position.set(x, 0, z);
        f.rotation.z = tilt;
        f.scale.setScalar(scale);
        const stem = new THREE.Mesh(new THREE.CylinderGeometry(0.015, 0.02, 0.2, 8), stemMat);
        stem.position.y = 0.1;
        const head = new THREE.Group();
        head.position.y = 0.21;
        head.rotation.x = 0.25;
        const core = new THREE.Mesh(new THREE.SphereGeometry(0.045, 12, 10), centerMat);
        head.add(core);
        for (let i = 0; i < 5; i++) {
            const a = (i / 5) * Math.PI * 2;
            const pet = new THREE.Mesh(petalGeo, petalMat);
            pet.position.set(Math.cos(a) * 0.068, 0, Math.sin(a) * 0.068);
            pet.rotation.y = -a;
            pet.castShadow = true;
            head.add(pet);
        }
        f.add(stem, head);
        island.add(f);
    };

    addFlower(1.42, -0.45, 1.1, -0.12);
    addFlower(1.22, -0.78, 0.85, 0.1);
    addFlower(1.18, 0.88, 0.95, -0.08);

    // Subtle tiny gold star resting by the books
    const miniStar = new THREE.Mesh(starGeo, goldMat);
    miniStar.scale.setScalar(0.55);
    miniStar.position.set(-0.72, 0.08, 1.28);
    miniStar.rotation.set(-0.7, 0.3, 0.2);
    miniStar.castShadow = true;
    island.add(miniStar);

    return island;
}

/* ---------- Sculpted 3D Dino Mascot (Inspired by dino-logo.png) ---------- */

function buildDino() {
    const skinMat = new THREE.MeshPhysicalMaterial({
        color: 0x4ade80,
        roughness: 0.44,
        metalness: 0.0,
        sheen: 0.45,
        sheenColor: 0xdcfce7,
        sheenRoughness: 0.68,
        clearcoat: 0.14,
        clearcoatRoughness: 0.38,
    });
    const darkGreenMat = new THREE.MeshPhysicalMaterial({
        color: 0x16a34a,
        roughness: 0.36,
        clearcoat: 0.25,
        clearcoatRoughness: 0.3,
    });
    const deepGreenMat = new THREE.MeshStandardMaterial({
        color: 0x15803d,
        roughness: 0.5,
    });
    const bellyMat = new THREE.MeshPhysicalMaterial({
        map: createBellyTexture(),
        roughness: 0.52,
        sheen: 0.35,
        sheenColor: 0xffffff,
    });
    const eyeMat = new THREE.MeshPhysicalMaterial({
        color: 0x090d16,
        roughness: 0.05,
        metalness: 0.04,
        clearcoat: 1.0,
        clearcoatRoughness: 0.04,
    });
    const whiteGlossMat = new THREE.MeshPhysicalMaterial({
        color: 0xffffff,
        roughness: 0.22,
        clearcoat: 0.65,
        clearcoatRoughness: 0.15,
    });
    const sparkleMat = new THREE.MeshBasicMaterial({ color: 0xffffff });
    const cheekMat = new THREE.MeshStandardMaterial({
        color: 0xfda4af,
        emissive: 0xfb7185,
        emissiveIntensity: 0.12,
        roughness: 0.65,
    });
    const mouthInnerMat = new THREE.MeshStandardMaterial({ color: 0x881337, roughness: 0.7 });
    const tongueMat = new THREE.MeshStandardMaterial({ color: 0xfb7185, roughness: 0.55 });
    const toeMat = new THREE.MeshStandardMaterial({ color: 0xdcfce7, roughness: 0.45 });
    const starBadgeMat = new THREE.MeshPhysicalMaterial({
        color: 0x22c55e,
        emissive: 0x16a34a,
        emissiveIntensity: 0.14,
        roughness: 0.24,
        clearcoat: 0.85,
    });

    const dino = new THREE.Group();
    const sphereGeo = new THREE.SphereGeometry(1, 36, 26);
    const crestGeo = createTeardropCrestGeometry(0.18, 0.34);

    const addPart = (geo, mat, pos, scale, parent = dino, shadows = true) => {
        const mesh = new THREE.Mesh(geo, mat);
        mesh.position.set(...pos);
        if (scale) mesh.scale.set(...scale);
        if (shadows) {
            mesh.castShadow = true;
            mesh.receiveShadow = true;
        }
        parent.add(mesh);
        return mesh;
    };

    // --- 1. Legs & 3-Toed Feet (grounded cleanly at y = 0) ---
    [-1, 1].forEach(side => {
        const legGroup = new THREE.Group();
        legGroup.position.set(side * 0.43, 0, 0.08);
        dino.add(legGroup);

        const thigh = addPart(new THREE.CapsuleGeometry(0.24, 0.32, 8, 20), skinMat, [0, 0.36, -0.02], [1, 1, 1.08], legGroup);
        thigh.rotation.x = 0.12;
        thigh.rotation.z = side * -0.08;

        // Foot pad
        addPart(sphereGeo, skinMat, [0, 0.12, 0.15], [0.27, 0.13, 0.38], legGroup);
        // 3 cute rounded toes
        [-0.13, 0, 0.13].forEach((tx, idx) => {
            addPart(sphereGeo, toeMat, [tx, 0.08, 0.46 - Math.abs(idx - 1) * 0.04], [0.065, 0.055, 0.09], legGroup);
        });
    });

    // --- 2. Sculpted Pear-Shaped Chubby Torso (LatheGeometry) ---
    const torsoCurve = new THREE.SplineCurve([
        new THREE.Vector2(0.01, 0.25),
        new THREE.Vector2(0.62, 0.34),
        new THREE.Vector2(0.88, 0.72),
        new THREE.Vector2(0.83, 1.18),
        new THREE.Vector2(0.64, 1.56),
        new THREE.Vector2(0.54, 1.82),
        new THREE.Vector2(0.01, 1.88),
    ]);
    const torsoGeo = new THREE.LatheGeometry(torsoCurve.getPoints(32), 40);
    torsoGeo.computeVertexNormals();
    const torso = addPart(torsoGeo, skinMat, [0, 0, 0], [1.0, 1.0, 0.94]);

    // Soft pastel belly patch
    const belly = addPart(sphereGeo, bellyMat, [0, 0.88, 0.42], [0.68, 0.56, 0.48], torso);
    belly.rotation.x = -0.08;

    // Back spine crests
    [
        [0, 1.38, -0.78, -1.1, 0.95],
        [0, 0.98, -0.88, -1.35, 0.88],
    ].forEach(([x, y, z, rx, s]) => {
        const c = addPart(crestGeo, darkGreenMat, [x, y, z], [s, s, s], dino);
        c.rotation.x = rx;
    });

    // --- 3. Curved Expressive Tail (with wag pivot) ---
    const tailPivot = new THREE.Group();
    tailPivot.position.set(0, 0.58, -0.62);
    dino.add(tailPivot);

    const tailCurve = new THREE.CatmullRomCurve3([
        new THREE.Vector3(0, 0.04, 0.12),
        new THREE.Vector3(0, -0.05, -0.45),
        new THREE.Vector3(0, 0.12, -0.96),
        new THREE.Vector3(0, 0.46, -1.28),
    ]);
    const tailGeo = createTaperedTubeGeometry(tailCurve, 28, 18, u => 0.42 * Math.pow(1 - u, 0.72) + 0.065);
    addPart(tailGeo, skinMat, [0, 0, 0], null, tailPivot);
    addPart(sphereGeo, skinMat, [0, 0.46, -1.28], [0.085, 0.085, 0.085], tailPivot);

    // Tail ridge crests
    [
        [0, 0.16, -0.48, -1.45, 0.68],
        [0, 0.28, -0.88, -1.05, 0.55],
    ].forEach(([x, y, z, rx, s]) => {
        const tc = addPart(crestGeo, darkGreenMat, [x, y, z], [s, s, s], tailPivot);
        tc.rotation.x = rx;
    });

    // --- 4. Head Group (neck pivot for smooth pointer tracking & nodding) ---
    const head = new THREE.Group();
    head.position.set(0, 1.72, 0.08);
    dino.add(head);

    // Cranium + plump cheeks + soft snout
    addPart(sphereGeo, skinMat, [0, 0.44, -0.02], [0.86, 0.78, 0.82], head);
    addPart(sphereGeo, skinMat, [0, 0.18, 0.54], [0.58, 0.34, 0.48], head);
    [-1, 1].forEach(side => {
        addPart(sphereGeo, skinMat, [side * 0.46, 0.21, 0.36], [0.36, 0.26, 0.34], head);
        const blush = addPart(sphereGeo, cheekMat, [side * 0.55, 0.22, 0.68], [0.14, 0.085, 0.045], head, false);
        blush.rotation.y = side * 0.45;
        blush.rotation.x = -0.08;
        addPart(sphereGeo, deepGreenMat, [side * 0.11, 0.3, 0.98], [0.036, 0.026, 0.025], head, false);
    });

    // Expressive glossy eyes with animated eyelids
    const eyelids = [];
    [-1, 1].forEach(side => {
        const eyeSlot = new THREE.Group();
        eyeSlot.position.set(side * 0.34, 0.48, 0.72);
        eyeSlot.rotation.y = side * 0.28;
        eyeSlot.rotation.x = -0.08;
        head.add(eyeSlot);

        addPart(sphereGeo, eyeMat, [0, 0, 0], [0.145, 0.175, 0.1], eyeSlot, false);
        addPart(sphereGeo, sparkleMat, [-0.045 * side, 0.055, 0.092], [0.046, 0.052, 0.026], eyeSlot, false);
        addPart(sphereGeo, sparkleMat, [0.045 * side, -0.045, 0.09], [0.024, 0.024, 0.015], eyeSlot, false);

        const lidGeo = new THREE.SphereGeometry(0.175, 22, 14, 0, Math.PI * 2, 0, Math.PI * 0.56);
        const lid = new THREE.Mesh(lidGeo, skinMat);
        lid.scale.set(1.0, 1.15, 0.72);
        lid.rotation.x = -1.72; // Open state tucked cleanly behind brow
        eyeSlot.add(lid);
        eyelids.push(lid);
    });

    // Happy 3D smile cavity bent smoothly around snout curvature
    const mouthGroup = new THREE.Group();
    mouthGroup.position.set(0, 0.11, 0.95);
    mouthGroup.rotation.x = 0.18;
    head.add(mouthGroup);

    const smileCurve = new THREE.Shape();
    smileCurve.moveTo(-0.24, 0.03);
    smileCurve.quadraticCurveTo(0, -0.02, 0.24, 0.03);
    smileCurve.quadraticCurveTo(0.22, -0.2, 0, -0.21);
    smileCurve.quadraticCurveTo(-0.22, -0.2, -0.24, 0.03);
    const mouthGeo = new THREE.ExtrudeGeometry(smileCurve, {
        depth: 0.1,
        bevelEnabled: true,
        bevelThickness: 0.015,
        bevelSize: 0.012,
        bevelSegments: 2,
        curveSegments: 16,
    });
    mouthGeo.center();
    const mouthPos = mouthGeo.attributes.position;
    for (let i = 0; i < mouthPos.count; i++) {
        const vx = mouthPos.getX(i);
        mouthPos.setZ(i, mouthPos.getZ(i) - vx * vx * 0.85);
    }
    mouthGeo.computeVertexNormals();
    addPart(mouthGeo, mouthInnerMat, [0, 0, 0.035], null, mouthGroup, false);
    addPart(sphereGeo, tongueMat, [0, -0.065, 0.07], [0.13, 0.065, 0.065], mouthGroup, false);
    [-1, 1].forEach(side => {
        const fang = addPart(new THREE.ConeGeometry(0.03, 0.06, 10), whiteGlossMat, [side * 0.12, 0.04, 0.078], null, mouthGroup, false);
        fang.rotation.x = Math.PI;
    });

    // Head dorsal crests arcing from crown to nape
    [
        [0, 1.15, -0.06, -0.15, 1.0],
        [0, 1.02, -0.5, -0.6, 1.05],
        [0, 0.7, -0.76, -1.05, 0.98],
        [0, 0.3, -0.82, -1.42, 0.88],
    ].forEach(([x, y, z, rx, s]) => {
        const hc = addPart(crestGeo, darkGreenMat, [x, y, z], [s, s, s], head);
        hc.rotation.x = rx;
    });

    // --- 5. Signature White & Green Headphones (from dino-logo.png) ---
    const headphones = new THREE.Group();
    head.add(headphones);

    const bandCurve = new THREE.CatmullRomCurve3([
        new THREE.Vector3(-0.9, 0.43, 0.08),
        new THREE.Vector3(-0.84, 0.96, 0.16),
        new THREE.Vector3(0, 1.27, 0.22),
        new THREE.Vector3(0.84, 0.96, 0.16),
        new THREE.Vector3(0.9, 0.43, 0.08),
    ]);
    const bandMesh = new THREE.Mesh(
        new THREE.TubeGeometry(bandCurve, 32, 0.075, 14, false),
        whiteGlossMat
    );
    bandMesh.castShadow = true;
    headphones.add(bandMesh);

    const cupStarGeo = createStarGeometry(0.11, 0.05, 0.03, 0.01);
    [-1, 1].forEach(side => {
        const cup = new THREE.Group();
        cup.position.set(side * 0.88, 0.43, 0.08);
        cup.rotation.z = side * -Math.PI / 2;
        headphones.add(cup);

        // Soft emerald ear cushion
        const pad = addPart(new THREE.TorusGeometry(0.21, 0.085, 16, 30), darkGreenMat, [0, -0.02, 0], null, cup);
        pad.rotation.x = Math.PI / 2;

        // White rounded ear cup dome
        addPart(new THREE.CylinderGeometry(0.24, 0.27, 0.14, 28), whiteGlossMat, [0, 0.06, 0], null, cup);
        addPart(sphereGeo, whiteGlossMat, [0, 0.12, 0], [0.24, 0.09, 0.24], cup);
        const ring = addPart(new THREE.TorusGeometry(0.23, 0.028, 12, 28), darkGreenMat, [0, 0.02, 0], null, cup);
        ring.rotation.x = Math.PI / 2;

        // Star emblem on ear cup
        const starBadge = addPart(cupStarGeo, starBadgeMat, [0, 0.21, 0], null, cup, false);
        starBadge.rotation.x = -Math.PI / 2;
    });

    // --- 6. Arms & Open 3D English Book (V-open toward Dino, paw cover facing out like logo) ---
    const bookGroup = new THREE.Group();
    bookGroup.position.set(0, 1.08, 1.08);
    bookGroup.rotation.x = 0.36;
    dino.add(bookGroup);

    const coverMat = new THREE.MeshPhysicalMaterial({
        map: createPawBookCoverTexture(),
        roughness: 0.35,
        clearcoat: 0.35,
    });
    const coverPlainMat = new THREE.MeshPhysicalMaterial({
        color: 0x16a34a,
        roughness: 0.38,
        clearcoat: 0.3,
    });
    const leftPageMat = new THREE.MeshStandardMaterial({ map: createBookPagesTexture('left'), roughness: 0.8 });
    const rightPageMat = new THREE.MeshStandardMaterial({ map: createBookPagesTexture('right'), roughness: 0.8 });

    // Book spine + golden ribbon bookmark
    addPart(new THREE.CylinderGeometry(0.055, 0.055, 0.68, 16), coverPlainMat, [0, 0, 0.02], null, bookGroup);
    const ribbon = addPart(new THREE.BoxGeometry(0.05, 0.18, 0.015), new THREE.MeshStandardMaterial({ color: 0xfacc15, roughness: 0.4 }), [0, -0.4, 0.01], null, bookGroup);
    ribbon.rotation.z = 0.08;

    // Angled left & right book wings opening toward Dino
    [-1, 1].forEach(side => {
        const wing = new THREE.Group();
        wing.position.set(side * 0.03, 0, 0);
        wing.rotation.y = side * 0.44;
        bookGroup.add(wing);

        addPart(new RoundedBoxGeometry(0.56, 0.68, 0.045, 3, 0.015), coverMat, [side * 0.28, 0, 0.024], null, wing);
        addPart(new RoundedBoxGeometry(0.5, 0.62, 0.065, 2, 0.018), new THREE.MeshStandardMaterial({ color: 0xfefce8, roughness: 0.82 }), [side * 0.26, 0, -0.022], null, wing);

        const pageFace = addPart(
            new THREE.PlaneGeometry(0.46, 0.56),
            side > 0 ? leftPageMat : rightPageMat,
            [side * 0.26, 0, -0.056],
            null,
            wing,
            false
        );
        pageFace.rotation.y = Math.PI;
    });

    // Cute arms reaching to grip the sides of the open book
    [-1, 1].forEach(side => {
        const armCurve = new THREE.CatmullRomCurve3([
            new THREE.Vector3(side * 0.65, 1.26, 0.22),
            new THREE.Vector3(side * 0.76, 1.14, 0.6),
            new THREE.Vector3(side * 0.54, 1.04, 0.89),
        ]);
        const armGeo = createTaperedTubeGeometry(armCurve, 16, 14, u => 0.145 - 0.025 * u);
        addPart(armGeo, skinMat, [0, 0, 0]);
        addPart(sphereGeo, skinMat, [side * 0.53, 1.04, 0.9], [0.135, 0.12, 0.14]);
    });

    return { dino, head, tailPivot, eyelids, bookGroup };
}

/* ---------- Orbiting Letter Blocks & Celebration Burst ---------- */

function createBeveledLetterBlock(text, bgHex, size = 0.68) {
    const { colorMap, bumpMap } = createLetterTextures(text, bgHex);
    const mat = new THREE.MeshPhysicalMaterial({
        map: colorMap,
        bumpMap,
        bumpScale: 0.016,
        roughness: 0.24,
        metalness: 0.04,
        clearcoat: 0.9,
        clearcoatRoughness: 0.1,
    });
    const mesh = new THREE.Mesh(new RoundedBoxGeometry(size, size, size, 4, size * 0.16), mat);
    mesh.castShadow = true;
    mesh.receiveShadow = true;
    return mesh;
}

function buildStarBurstPool(scene, starGeo, count = 14) {
    const mat = new THREE.MeshPhysicalMaterial({
        color: 0xfacc15,
        emissive: 0xf59e0b,
        emissiveIntensity: 0.35,
        roughness: 0.2,
        clearcoat: 0.9,
    });
    const items = [];
    for (let i = 0; i < count; i++) {
        const mesh = new THREE.Mesh(starGeo, mat);
        mesh.visible = false;
        scene.add(mesh);
        items.push({
            mesh,
            vel: new THREE.Vector3(),
            rotVel: new THREE.Vector3(),
            life: 0,
            maxLife: 0.9,
        });
    }

    return {
        trigger(origin) {
            for (let i = 0; i < items.length; i++) {
                const it = items[i];
                const angle = (i / items.length) * Math.PI * 2 + (Math.random() - 0.5) * 0.35;
                const speed = 2.0 + Math.random() * 1.8;
                it.mesh.position.copy(origin);
                it.mesh.position.y += 1.2 + Math.random() * 0.8;
                it.mesh.scale.setScalar(0.55 + Math.random() * 0.45);
                it.mesh.visible = true;
                it.vel.set(Math.cos(angle) * speed, 2.2 + Math.random() * 2.1, Math.sin(angle) * speed);
                it.rotVel.set(Math.random() * 6, Math.random() * 6, Math.random() * 6);
                it.life = it.maxLife;
            }
        },
        update(dt) {
            for (let i = 0; i < items.length; i++) {
                const it = items[i];
                if (it.life <= 0) continue;
                it.life -= dt;
                if (it.life <= 0) {
                    it.mesh.visible = false;
                    continue;
                }
                it.vel.y -= 5.8 * dt;
                it.mesh.position.addScaledVector(it.vel, dt);
                it.mesh.rotation.x += it.rotVel.x * dt;
                it.mesh.rotation.y += it.rotVel.y * dt;
                it.mesh.rotation.z += it.rotVel.z * dt;
                const s = (it.life / it.maxLife) * 0.75;
                it.mesh.scale.setScalar(Math.max(0.01, s));
            }
        },
    };
}

/* ---------- Hero 3D Scene ---------- */

function initHero() {
    const container = document.getElementById('hero-3d');
    if (!container) return;

    const stage = createStage(container, {
        fov: 36,
        camPos: [0.85, 1.85, 9.5],
        lookAt: [0, 1.08, 0],
        shadows: true,
        envIntensity: 0.65,
        exposure: 1.06,
    });
    if (!stage) return;

    const { renderer, scene, camera, onFrame } = stage;

    // 3-point studio lighting + real directional shadow map
    scene.add(new THREE.HemisphereLight(0xf0fdf4, 0x15803d, 0.72));

    const keyLight = new THREE.DirectionalLight(0xfffbeb, 2.25);
    keyLight.position.set(4.5, 8.5, 5.5);
    keyLight.castShadow = true;
    keyLight.shadow.mapSize.set(1024, 1024);
    keyLight.shadow.camera.left = -4.2;
    keyLight.shadow.camera.right = 4.2;
    keyLight.shadow.camera.top = 5.2;
    keyLight.shadow.camera.bottom = -3.4;
    keyLight.shadow.camera.near = 1;
    keyLight.shadow.camera.far = 20;
    keyLight.shadow.bias = -0.0004;
    keyLight.shadow.normalBias = 0.02;
    keyLight.shadow.radius = 2.5;
    keyLight.shadow.intensity = 0.88;
    scene.add(keyLight);

    const fillLight = new THREE.DirectionalLight(0xdbeafe, 0.7);
    fillLight.position.set(-5, 3.2, 4);
    scene.add(fillLight);

    const rimLight = new THREE.DirectionalLight(0xfef08a, 1.35);
    rimLight.position.set(-3.8, 4.8, -5.8);
    scene.add(rimLight);

    // OrbitControls: drag 360° smoothly without hijacking page scroll
    const controls = new OrbitControls(camera, renderer.domElement);
    controls.enableDamping = true;
    controls.dampingFactor = 0.06;
    controls.enableZoom = false;
    controls.enablePan = false;
    controls.minPolarAngle = Math.PI * 0.24;
    controls.maxPolarAngle = Math.PI * 0.54;
    controls.target.set(0, 1.08, 0);
    controls.update();

    const starGeo = createStarGeometry(0.22, 0.1, 0.08, 0.025);

    // Root diorama group so Dino stays grounded on the floating meadow island
    const diorama = new THREE.Group();
    scene.add(diorama);

    const island = buildDioramaIsland(starGeo);
    diorama.add(island);

    const { dino, head, tailPivot, eyelids, bookGroup } = buildDino();
    const dinoRig = new THREE.Group();
    dinoRig.add(dino);
    dinoRig.rotation.y = -0.22;
    diorama.add(dinoRig);

    // Orbiting beveled letter blocks (radii tuned so all cubes stay cleanly framed)
    const blockDefs = [
        ['A', '#f97316', 'A'],
        ['B', '#3b82f6', 'B'],
        ['C', '#ec4899', 'C'],
        ['Hi', '#8b5cf6', 'Hi!'],
        ['XP', '#eab308', 'Extra points!'],
    ];
    const orbitGroup = new THREE.Group();
    scene.add(orbitGroup);

    const blocks = blockDefs.map(([label, color, speech], i) => {
        const mesh = createBeveledLetterBlock(label, color, 0.6);
        mesh.userData = {
            angle: (i / blockDefs.length) * Math.PI * 2 + 0.55,
            radius: 2.15 + (i % 2) * 0.24,
            baseY: 0.95 + (i % 3) * 0.62,
            spinSpeed: 0.42 + i * 0.1,
            speech,
            pop: 0,
            hovered: false,
        };
        orbitGroup.add(mesh);
        return mesh;
    });

    // Orbiting 3D golden stars framed above/around Dino without crossing the eyes
    const orbitStarMat = new THREE.MeshPhysicalMaterial({
        color: 0xfacc15,
        emissive: 0xf59e0b,
        emissiveIntensity: 0.22,
        metalness: 0.35,
        roughness: 0.2,
        clearcoat: 0.9,
    });
    const orbitStars = [0, 1, 2, 3].map(i => {
        const s = new THREE.Mesh(starGeo, orbitStarMat);
        s.scale.setScalar(0.7 + (i % 2) * 0.22);
        s.castShadow = true;
        s.userData = {
            angle: (i / 4) * Math.PI * 2 + 0.9,
            radius: 1.9 + (i % 2) * 0.35,
            baseY: 2.75 + (i % 2) * 0.3,
            spin: 0.8 + i * 0.15,
        };
        orbitGroup.add(s);
        return s;
    });

    // Floating soft glow sparkles
    const sparkleCount = 48;
    const sparklePos = new Float32Array(sparkleCount * 3);
    for (let i = 0; i < sparkleCount; i++) {
        sparklePos[i * 3] = (Math.random() - 0.5) * 7.5;
        sparklePos[i * 3 + 1] = -0.3 + Math.random() * 4.4;
        sparklePos[i * 3 + 2] = (Math.random() - 0.5) * 6.5;
    }
    const sparkleGeo = new THREE.BufferGeometry();
    sparkleGeo.setAttribute('position', new THREE.BufferAttribute(sparklePos, 3));
    const sparkles = new THREE.Points(
        sparkleGeo,
        new THREE.PointsMaterial({
            map: createGlowTexture(),
            size: 0.22,
            transparent: true,
            opacity: 0.9,
            depthWrite: false,
            sizeAttenuation: true,
        })
    );
    scene.add(sparkles);

    const starBurst = buildStarBurstPool(scene, starGeo);

    // Interaction state (reused objects — zero per-frame allocations)
    const pointerTarget = { x: 0, y: 0 };
    const pointerNdc = new THREE.Vector2();
    const raycaster = new THREE.Raycaster();
    const burstOrigin = new THREE.Vector3();
    const downPos = { x: 0, y: 0 };
    const interactables = [dino, ...blocks];

    let jumpTime = -1;
    let blinkTimer = 2.6;
    let blinkProgress = -1;
    let winkTimer = 0;
    let isDragging = false;
    let wasDragged = false;

    const updateNdc = e => {
        const rect = renderer.domElement.getBoundingClientRect();
        pointerNdc.set(
            ((e.clientX - rect.left) / rect.width) * 2 - 1,
            -((e.clientY - rect.top) / rect.height) * 2 + 1
        );
        pointerTarget.x = pointerNdc.x;
        pointerTarget.y = -pointerNdc.y;
    };

    controls.addEventListener('start', () => {
        isDragging = true;
        container.style.cursor = 'grabbing';
    });
    controls.addEventListener('end', () => {
        isDragging = false;
        container.style.cursor = 'grab';
    });

    renderer.domElement.addEventListener('pointerdown', e => {
        downPos.x = e.clientX;
        downPos.y = e.clientY;
        wasDragged = false;
    });

    renderer.domElement.addEventListener('pointermove', e => {
        if (Math.hypot(e.clientX - downPos.x, e.clientY - downPos.y) > 6) {
            wasDragged = true;
        }
        updateNdc(e);
        if (isDragging) return;

        raycaster.setFromCamera(pointerNdc, camera);
        const hits = raycaster.intersectObjects(interactables, true);

        blocks.forEach(b => { b.userData.hovered = false; });
        if (hits.length > 0) {
            container.style.cursor = 'pointer';
            const hitObj = hits[0].object;
            if (blocks.includes(hitObj)) {
                hitObj.userData.hovered = true;
            }
        } else {
            container.style.cursor = 'grab';
        }
    });

    renderer.domElement.addEventListener('pointerleave', () => {
        pointerTarget.x = 0;
        pointerTarget.y = 0;
        blocks.forEach(b => { b.userData.hovered = false; });
    });

    renderer.domElement.addEventListener('click', e => {
        if (wasDragged) return;

        updateNdc(e);
        raycaster.setFromCamera(pointerNdc, camera);
        const hits = raycaster.intersectObjects(interactables, true);
        if (!hits.length) return;

        const hitObj = hits[0].object;
        if (blocks.includes(hitObj)) {
            hitObj.userData.pop = 1.0;
            if (typeof speakWord === 'function') speakWord(hitObj.userData.speech);
            return;
        }

        if (jumpTime < 0) {
            jumpTime = 0;
            winkTimer = 0.65;
            dinoRig.getWorldPosition(burstOrigin);
            starBurst.trigger(burstOrigin);
            if (typeof speakWord === 'function') speakWord('Hello! I am Dino!');
        }
    });

    onFrame((t, dt) => {
        const motion = reduceMotion ? 0 : 1;
        controls.update(dt);

        // Gentle floating diorama motion
        const floatY = Math.sin(t * 1.45) * 0.055 * motion;
        diorama.position.y = floatY;

        // Dino breathing + jump squash-and-stretch
        let jumpY = 0;
        let squash = 1;
        let jumpSpin = 0;
        if (jumpTime >= 0) {
            jumpTime += dt;
            const p = jumpTime / 0.85;
            if (p >= 1) {
                jumpTime = -1;
            } else {
                jumpY = Math.sin(p * Math.PI) * 1.05;
                const bounce = Math.sin(p * Math.PI * 2);
                squash = 1 + bounce * 0.08;
                jumpSpin = Math.sin(p * Math.PI) * 0.35;
            }
        }

        const breath = 1 + Math.sin(t * 2.4) * 0.014 * motion;
        dinoRig.position.y = jumpY;
        dinoRig.scale.set(
            (1 / Math.sqrt(squash)) * breath,
            squash * (2 - breath),
            (1 / Math.sqrt(squash)) * breath
        );
        if (island.userData.contactShadow) {
            const sh = Math.max(0.45, 1 - jumpY * 0.38);
            island.userData.contactShadow.scale.setScalar(sh);
            island.userData.contactShadow.material.opacity = sh;
        }

        // Smooth pointer look & wagging tail
        const desiredRigY = -0.22 + pointerTarget.x * 0.25 + jumpSpin;
        dinoRig.rotation.y = THREE.MathUtils.damp(dinoRig.rotation.y, desiredRigY, 5, dt);
        head.rotation.y = THREE.MathUtils.damp(head.rotation.y, pointerTarget.x * 0.35, 6, dt);
        head.rotation.x = THREE.MathUtils.damp(head.rotation.x, pointerTarget.y * 0.22, 6, dt);
        head.rotation.z = THREE.MathUtils.damp(head.rotation.z, -pointerTarget.x * 0.08, 5, dt);

        const tailSpeed = jumpTime >= 0 ? 14 : 3.4;
        tailPivot.rotation.y = Math.sin(t * tailSpeed) * 0.36 * motion;
        tailPivot.rotation.x = Math.cos(t * tailSpeed * 0.5) * 0.08 * motion;

        bookGroup.rotation.z = Math.sin(t * 1.8) * 0.03 * motion;

        // Natural blinking + playful wink on click
        blinkTimer -= dt;
        if (blinkTimer <= 0 && blinkProgress < 0) {
            blinkProgress = 0;
            blinkTimer = 2.8 + Math.random() * 2.5;
        }
        let blinkAmount = 0;
        if (blinkProgress >= 0) {
            blinkProgress += dt * 7.5;
            if (blinkProgress >= 1) blinkProgress = -1;
            else blinkAmount = Math.sin(blinkProgress * Math.PI);
        }
        if (winkTimer > 0) winkTimer = Math.max(0, winkTimer - dt);

        eyelids[0].rotation.x = THREE.MathUtils.lerp(-1.72, 1.48, blinkAmount);
        eyelids[1].rotation.x = THREE.MathUtils.lerp(
            -1.72,
            1.48,
            Math.max(blinkAmount, winkTimer > 0 ? 0.94 : 0)
        );

        // Orbiting letter blocks
        for (let i = 0; i < blocks.length; i++) {
            const b = blocks[i];
            const d = b.userData;
            const a = d.angle + t * 0.36 * motion;
            d.pop = Math.max(0, d.pop - dt * 2.4);
            const popLift = Math.sin(d.pop * Math.PI) * 0.42;

            b.position.set(
                Math.cos(a) * d.radius,
                d.baseY + Math.sin(t * 1.7 + d.angle) * 0.14 * motion + popLift,
                Math.sin(a) * d.radius * 0.72
            );
            b.rotation.x = t * d.spinSpeed * motion + d.pop * Math.PI * 2;
            b.rotation.y = t * d.spinSpeed * 1.25 * motion;

            const targetScale = d.hovered ? 1.15 : 1 + d.pop * 0.18;
            const nextScale = THREE.MathUtils.damp(b.scale.x, targetScale, 10, dt);
            b.scale.setScalar(nextScale);
        }

        // Orbiting 3D stars
        for (let i = 0; i < orbitStars.length; i++) {
            const s = orbitStars[i];
            const d = s.userData;
            const a = d.angle - t * 0.28 * motion;
            s.position.set(
                Math.cos(a) * d.radius,
                d.baseY + Math.cos(t * 2.1 + d.angle) * 0.16 * motion,
                Math.sin(a) * d.radius * 0.68
            );
            s.rotation.y = t * d.spin * motion;
            s.rotation.z = Math.sin(t * 1.5 + d.angle) * 0.25 * motion;
        }

        sparkles.rotation.y = t * 0.06 * motion;
        starBurst.update(dt);
    });

    renderer.render(scene, camera);
    container.classList.add('ready');
}

/* ---------- CTA Banner 3D Depth Scene ---------- */

function initCta() {
    const container = document.getElementById('cta-3d');
    if (!container) return;

    const stage = createStage(container, {
        fov: 40,
        camPos: [0, 0, 10.5],
        lookAt: [0, 0, 0],
        shadows: false,
        envIntensity: 0.75,
        exposure: 1.05,
    });
    if (!stage) return;

    const { renderer, scene, camera, onFrame } = stage;
    scene.fog = new THREE.FogExp2(0x16a34a, 0.045);

    scene.add(new THREE.HemisphereLight(0xffffff, 0x14532d, 1.15));
    const key = new THREE.DirectionalLight(0xfffbeb, 1.9);
    key.position.set(4, 6, 7);
    scene.add(key);
    const rim = new THREE.DirectionalLight(0xfef08a, 0.9);
    rim.position.set(-5, -3, 4);
    scene.add(rim);

    const floatGroup = new THREE.Group();
    scene.add(floatGroup);

    const letters = 'ABCDEFGHKMNPRSTW'.split('');
    const palettes = [
        ['#14532d', '#fde047'],
        ['#166534', '#ffffff'],
        ['#15803d', '#bbf7d0'],
        ['#047857', '#fed7aa'],
        ['#16a34a', '#e0f2fe'],
    ];

    const blocks = letters.map((ch, i) => {
        const [bg, fg] = palettes[i % palettes.length];
        const { colorMap, bumpMap } = createLetterTextures(ch, bg, fg);
        const size = 0.65 + (i % 3) * 0.18;
        const mat = new THREE.MeshPhysicalMaterial({
            map: colorMap,
            bumpMap,
            bumpScale: 0.015,
            roughness: 0.28,
            clearcoat: 0.8,
            clearcoatRoughness: 0.15,
            transparent: true,
            opacity: 0.72,
        });
        const mesh = new THREE.Mesh(new RoundedBoxGeometry(size, size, size, 3, size * 0.16), mat);

        // Frame left and right flanks so center CTA headline & subtitle stay crystal-clear
        const side = i % 2 === 0 ? -1 : 1;
        const x = side * (5.9 + (i % 4) * 1.75) + (Math.random() - 0.5) * 1.1;
        const y = ((i % 4) - 1.5) * 1.6 + (Math.random() - 0.5) * 0.8;
        const z = -1.4 - (i % 4) * 1.45;
        mesh.position.set(x, y, z);
        mesh.userData = {
            y0: y,
            speed: 0.22 + (i % 4) * 0.08,
            phase: i * 0.85,
        };
        floatGroup.add(mesh);
        return mesh;
    });

    // Extruded 3D stars & floating glossy rings in depth
    const starGeo = createStarGeometry(0.28, 0.13, 0.09, 0.03);
    const starMat = new THREE.MeshPhysicalMaterial({
        color: 0xfde047,
        emissive: 0xfacc15,
        emissiveIntensity: 0.22,
        roughness: 0.22,
        clearcoat: 0.9,
        transparent: true,
        opacity: 0.82,
    });
    const torusGeo = new THREE.TorusGeometry(0.32, 0.09, 14, 28);
    const torusMat = new THREE.MeshPhysicalMaterial({
        color: 0x86efac,
        roughness: 0.25,
        clearcoat: 0.75,
        transparent: true,
        opacity: 0.62,
    });

    const accents = [];
    for (let i = 0; i < 8; i++) {
        const isStar = i % 2 === 0;
        const mesh = new THREE.Mesh(isStar ? starGeo : torusGeo, isStar ? starMat : torusMat);
        const side = i % 2 === 0 ? -1 : 1;
        const x = side * (6.2 + (i % 3) * 1.8);
        const y = ((i % 3) - 1) * 1.75;
        const z = -1.0 - (i % 3) * 1.5;
        mesh.position.set(x, y, z);
        mesh.userData = { y0: y, speed: 0.35 + i * 0.06, phase: i * 1.1 };
        floatGroup.add(mesh);
        accents.push(mesh);
    }

    // Subtle mouse parallax across the CTA banner
    const wrap = container.closest('.cta-3d-wrap');
    const parallax = { x: 0, y: 0 };
    if (wrap) {
        wrap.addEventListener('pointermove', e => {
            const r = wrap.getBoundingClientRect();
            parallax.x = ((e.clientX - r.left) / r.width - 0.5) * 0.9;
            parallax.y = ((e.clientY - r.top) / r.height - 0.5) * -0.45;
        });
        wrap.addEventListener('pointerleave', () => {
            parallax.x = 0;
            parallax.y = 0;
        });
    }

    onFrame((t, dt) => {
        const motion = reduceMotion ? 0 : 1;
        camera.position.x = THREE.MathUtils.damp(camera.position.x, parallax.x, 4, dt);
        camera.position.y = THREE.MathUtils.damp(camera.position.y, parallax.y, 4, dt);
        camera.lookAt(0, 0, 0);

        if (!motion) return;

        for (let i = 0; i < blocks.length; i++) {
            const b = blocks[i];
            const d = b.userData;
            b.position.y = d.y0 + Math.sin(t * d.speed * 2.1 + d.phase) * 0.42;
            b.rotation.x = t * d.speed;
            b.rotation.y = t * d.speed * 1.35;
        }
        for (let i = 0; i < accents.length; i++) {
            const a = accents[i];
            const d = a.userData;
            a.position.y = d.y0 + Math.cos(t * d.speed * 1.8 + d.phase) * 0.35;
            a.rotation.x = t * d.speed * 0.9;
            a.rotation.y = t * d.speed * 1.4;
        }
    });

    renderer.render(scene, camera);
}

initHero();
initCta();
