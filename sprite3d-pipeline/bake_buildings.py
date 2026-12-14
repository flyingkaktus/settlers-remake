"""Bake Banana sprite detail into the existing Roman TRELLIS UV maps.

Run with Python 3, numpy, numba and opencv-python-headless. Always start from
the unmodified banana-test exports so consecutive builds never stack filters.
"""
from pathlib import Path
import json
import struct
import numpy as np
import cv2
from numba import njit
from building_joinery import add_joinery

ROOT = Path(__file__).resolve().parent / "output"
ROMAN = ROOT / "roman"
SOURCE = ROOT / "workflow-v2/banana-test"


def load(path):
    raw = path.read_bytes()
    size = struct.unpack_from("<I", raw, 12)[0]
    doc = json.loads(raw[20:20+size])
    data = bytearray(raw[28+size:])
    views = doc["bufferViews"]
    def array(i, dim):
        a = doc["accessors"][i]
        v = views[a["bufferView"]]
        assert "byteStride" not in v and not a.get("byteOffset")
        dtype = {5123: "<u2", 5125: "<u4", 5126: "<f4"}[a["componentType"]]
        return np.frombuffer(data, dtype, a["count"] * dim, v.get("byteOffset", 0)).reshape(-1, dim)
    mesh = doc["meshes"][0]["primitives"][0]
    attrs = mesh["attributes"]
    pos, normals, uv = [array(attrs[k], d) for k, d in zip(("POSITION", "NORMAL", "TEXCOORD_0"), (3, 3, 2))]
    faces = array(mesh["indices"], 1).reshape(-1, 3)
    v = views[doc["images"][0]["bufferView"]]
    image = cv2.imdecode(np.frombuffer(data, 'u1', v["byteLength"], v["byteOffset"]), cv2.IMREAD_COLOR)
    return doc, data, pos, normals, uv, faces, image


@njit(cache=True)
def raster(points, faces, values, height, width):
    """Orthographic z-buffer with barycentric interpolation at texel centres."""
    depth = np.full((height, width), -np.inf, np.float32)
    result = np.zeros((height, width, values.shape[1]), np.float32)
    for a, b, c in faces:
        x, y, z = points[a]
        u, v, w = points[b]
        r, s, t = points[c]
        det = (u-x)*(s-y) - (v-y)*(r-x)
        if abs(det) < 1e-8:
            continue
        for j in range(max(0, int(min(y,v,s))), min(height, int(max(y,v,s))+1)):
            for i in range(max(0, int(min(x,u,r))), min(width, int(max(x,u,r))+1)):
                f = ((i+0.5-x)*(s-y) - (j+0.5-y)*(r-x))/det
                g = ((j+0.5-y)*(u-x) - (i+0.5-x)*(v-y))/det
                if f < 0 or g < 0 or f+g > 1:
                    continue
                d = z + f*(w-z) + g*(t-z)
                if d > depth[j,i]:
                    depth[j,i] = d
                    for k in range(values.shape[1]):
                        result[j,i,k] = (1-f-g)*values[a,k] + f*values[b,k] + g*values[c,k]
    return depth, result


def rotation(yaw):
    a = np.radians(yaw)
    c, s = np.cos(a), np.sin(a)
    return np.array([[c,0,s], [0,1,0], [-s,0,c]], np.float32)


def project(pos, yaw, pitch, h, w):
    c, s = np.cos(np.radians(pitch)), np.sin(np.radians(pitch))
    view = np.array([[1,0,0], [0,-c,s], [0,s,c]], np.float32) @ rotation(yaw)
    p = pos @ view.T
    p[:, :2] -= p[:, :2].min(axis=0)
    p[:, :2] *= [w,h] / p[:, :2].max(axis=0)
    return p, view


def render(pos, uv, faces, atlas, yaw, pitch, h, w):
    p, _ = project(pos, yaw, pitch, h, w)
    depth, coords = raster(p, faces, uv, h, w)
    coords *= atlas.shape[1::-1]
    result = cv2.remap(atlas, coords-0.5, None, cv2.INTER_LINEAR)
    result[~np.isfinite(depth)] = 0
    return result, np.isfinite(depth)


def sky_access(pos, normals, faces):
    """Cosine-weighted sky visibility at mesh vertices, including overhangs."""
    light = np.zeros(len(pos), np.float32)
    total = light.copy()
    for i in range(24):
        pitch = np.degrees(np.arcsin((i + .5) / 24))
        p, view = project(pos, i * 137.508, pitch, 512, 512)
        depth, _ = raster(p, faces, pos[:, :0], 512, 512)
        x, y = np.clip(p[:, :2].astype(int), 0, 511).T
        weight = np.maximum(0, normals @ view[2])
        total += weight
        light += weight * (depth[y, x] <= p[:, 2] + .016)
    return light / np.maximum(total, .001)


def bake(pos, normals, uv, faces, atlas, sprite, yaw, pitch):
    # Register small differences between the generated mesh and the painted
    # silhouette. Bound the displacement to avoid moving entire windows.
    size = 384
    preview, _ = render(pos, uv, faces, atlas, yaw, pitch, size, size)
    ref = cv2.resize(sprite, (size, size), interpolation=cv2.INTER_AREA)
    ref[ref[:, :, 3] < 128] = 0
    def gray(im):
        return cv2.GaussianBlur(cv2.cvtColor(im, cv2.COLOR_BGR2GRAY), (7, 7), 2)
    flow = cv2.calcOpticalFlowFarneback(gray(preview), gray(ref), None, .5, 3, 35, 4, 7, 1.5, 0)
    flow = np.clip(flow, -16, 16)

    # Reproject each UV texel into the sprite. Test visibility against a
    # depth buffer so doors and roof tiles never wrap through the building.
    h, w = sprite.shape[:2]
    p, view = project(pos, yaw, pitch, h, w)
    depth, _ = raster(p, faces, uv, h, w)
    texels = np.column_stack((uv, np.zeros(len(uv), np.float32)))
    texels[:, :2] *= atlas.shape[1::-1]
    facing = normals @ view[2]
    coverage, samples = raster(texels, faces, np.column_stack((p, facing, sky_access(pos, normals, faces), pos[:, 1])), *atlas.shape[:2])
    xy = samples[:, :, :2] - .5
    front = cv2.remap(depth, xy, None, cv2.INTER_NEAREST, borderValue=-100)
    visible = np.isfinite(coverage) & (np.abs(front - samples[:, :, 2]) < .018)
    coords = (xy + .5) * np.array([size/w, size/h], np.float32) - .5
    shift = cv2.remap(flow, coords, None, cv2.INTER_LINEAR)
    shift *= [w/size, h/size]
    paint = cv2.remap(sprite, xy + shift, None, cv2.INTER_LINEAR)
    weight = visible * np.clip((samples[:, :, 3] - .08) * 2.5, 0, 1) * (paint[:, :, 3]/255.)
    if weight.sum() < 1000:
        raise ValueError("Too little visible surface to transfer the sprite")

    # Transfer the sprite's palette to unseen faces too. Estimate the colour
    # correction per atlas colour bin, with a bias toward the source for rare
    # colours. Preserve the generated grain and relief on the back of the mesh.
    bins = (atlas.astype(np.int32) // 32) @ np.array([64, 8, 1], np.int32)
    count = np.bincount(bins.ravel(), weight.ravel(), minlength=512)
    delta = paint[:, :, :3].astype(np.float32) - atlas
    corrected = atlas.astype(np.float32)
    for channel in range(3):
        total = np.bincount(bins.ravel(), (weight * delta[:, :, channel]).ravel(), minlength=512)
        corrected[:, :, channel] += .65 * (total / (count + 80))[bins]
    # Keep tile edges and thatch highlights clear at the map zoom level.
    detail = paint[:, :, :3].astype(np.float32)
    detail += .30 * (detail - cv2.GaussianBlur(detail, (5, 5), 1.1))
    mix = (.88 * weight)[:, :, None]
    result = corrected + mix * (detail - corrected)

    # The visible sprite already has painted shadows. Give the other sides
    # more depth, especially in recessed windows, eaves and along the ground.
    shade = (1 - samples[:, :, 4]) * (.24 - .15 * weight)
    shade += .15 * np.exp(-samples[:, :, 5] / .085)
    result *= (1.055 - shade[:, :, None]) * np.array([.965, .995, 1.015], np.float32)

    # Extend island colours into the gutter for bilinear and mip sampling.
    outside = (~np.isfinite(coverage)).astype(np.uint8)
    distance, labels = cv2.distanceTransformWithLabels(outside, cv2.DIST_L2, 5,
                                                      labelType=cv2.DIST_LABEL_PIXEL)
    edge = (outside != 0) & (distance <= 4)
    result[edge] = result[outside == 0][labels[edge] - 1]
    return np.clip(result, 0, 255).astype(np.uint8)


def save(path, doc, data, atlas):
    # In the Blender exports the sole PNG is the last binary buffer view.
    image = doc["images"][0]
    v = doc["bufferViews"][image["bufferView"]]
    assert image["mimeType"] == "image/png" and 0 <= len(data)-v["byteOffset"]-v["byteLength"] < 4
    ok, encoded = cv2.imencode(".png", atlas)
    if not ok:
        raise ValueError("PNG encoding failed")
    binary = data[:v["byteOffset"]] + encoded.tobytes()
    v["byteLength"] = len(encoded)
    doc["buffers"][0]["byteLength"] = len(binary)
    binary += b"\0" * (-len(binary) % 4)
    header = json.dumps(doc, separators=(",", ":")).encode()
    header += b" " * (-len(header) % 4)
    glb = struct.pack("<4sIII4s", b"glTF", 2, 28+len(header)+len(binary), len(header), b"JSON")
    path.write_bytes(glb + header + struct.pack("<I4s", len(binary), b"BIN\0") + binary)


def source_path(name):
    # The first export contains a flat facade for the lookout and rectangular
    # ground planes under the harbour and mine. The alternate lumberjack mesh
    # has a higher ridge and a steeper roof when seen at eye level.
    if name == "lookout_tower":
        return SOURCE / "lookout_fix/v6d135_final.glb"
    folder = SOURCE / "existing" if name in ("harbor", "ironmine", "lumberjack") else SOURCE
    return folder / ("roman_building_" + name + ".glb")


def remove_plinth(doc, pos, normals, uv, faces):
    # The stonecutter export includes a thin rectangular backing under the
    # rocks. Compact the four accessors in place, keeping buffer offsets valid.
    keep = faces[pos[faces, 1].max(axis=1) > .052]
    used, remapped = np.unique(keep.ravel(), return_inverse=True)
    mesh = doc["meshes"][0]["primitives"][0]
    for attr, values in zip(("POSITION", "NORMAL", "TEXCOORD_0"), (pos, normals, uv)):
        values[:len(used)] = values[used]
        doc["accessors"][mesh["attributes"][attr]]["count"] = len(used)
    faces[:len(keep)] = remapped.reshape(-1, 3)
    doc["accessors"][mesh["indices"]]["count"] = keep.size
    return pos[:len(used)], normals[:len(used)], uv[:len(used)], faces[:len(keep)]


def build(name, yaw, pitch):
    stem = "roman_building_" + name
    doc, data, pos, normals, uv, faces, atlas = load(source_path(name))
    if name == "stonecutter":
        pos, normals, uv, faces = remove_plinth(doc, pos, normals, uv, faces)
        pos[:, 1] -= pos[:, 1].min()
    sprite = cv2.imread(str(ROMAN / "graphics-upscaled" / (stem + ".png")), cv2.IMREAD_UNCHANGED)
    result = bake(pos, normals, uv, faces, atlas, sprite, yaw, pitch)
    if name == "lumberjack":
        # Raise the lintel and porch together after projection. The wall band
        # ends below the awning. The detached log pile starts beyond z=0.45.
        wall = pos[:, 2] < .45
        t = np.clip((pos[wall, 1] - .08) / .38, 0, 1)
        lift = .20
        pos[wall, 1] += lift * t*t * (3 - 2*t)
        # Inverse transpose of the local stretch for the wall normals.
        normals[wall, 1] /= 1 + lift * 6*t*(1-t) / .38
        normals[wall] /= np.maximum(np.linalg.norm(normals[wall], axis=1, keepdims=True), 1e-8)
    if name in ("lumberjack", "sawmill", "small_livinghouse"):
        data, pos, normals, result = add_joinery(name, doc, pos, normals, uv, faces, result)
    # Both game cameras use a 35 degree base rotation. Apply only the
    # per-building orientation difference, leaving sizes and UVs intact.
    orient = rotation(yaw - 35)
    pos[:] = pos @ orient.T
    normals[:] = normals @ orient.T
    attrs = doc["meshes"][0]["primitives"][0]["attributes"]
    doc["accessors"][attrs["POSITION"]].update(min=pos.min(axis=0).tolist(), max=pos.max(axis=0).tolist())
    doc["images"][0]["name"] = stem + "_banana_v2"
    save(ROMAN / "graphics-glb" / (stem + ".glb"), doc, data, result)


if __name__ == "__main__":
    cv2.setNumThreads(1)
    for line in Path(__file__).with_name("building_views.txt").read_text().splitlines():
        name, yaw, pitch = line.split()
        build(name, int(yaw), int(pitch))
        print(name, flush=True)
