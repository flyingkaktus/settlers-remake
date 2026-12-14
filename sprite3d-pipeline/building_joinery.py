"""Small-scale joinery in local wall coordinates of the Roman exports."""
import numpy as np


def add_joinery(name, doc, pos, normals, uv, faces, atlas):
    # Reserve a separate strip for wood, glass and hardware, keeping every
    # source atlas texel and its original centre intact.
    height, width = atlas.shape[:2]
    palette = [(60, 30, 18), (137, 68, 32), (163, 87, 40), (104, 51, 24),
               (62, 53, 49), (231, 160, 62), (255, 190, 85), (196, 123, 56)]
    y, x = np.indices((64, 64))
    strip = np.zeros((height, 64, 3), np.uint8)
    for i, rgb in enumerate(palette):
        grain = 1 + .10 * np.sin(x * 1.8 + np.sin(y * .14 + i)) + .07 * np.cos(x * .65 + i)
        grain += .085 * np.sin(y * .27 + x * .49) * np.cos(y * .16 - x * .73)
        if i in (5, 6):
            grain = 1.08 - .32 * y / 64
        grain *= np.where(x < 7, 1.28, np.where(x > 56, .63, 1))
        strip[i*64:i*64+64] = np.clip(grain[:, :, None] * rgb[::-1], 0, 255)
    atlas = np.hstack((atlas, strip))
    uv[:, 0] *= width / (width + 64)
    vertices, directions, coords, triangles = [], [], [], []

    def beam(x, y, z, w, h, d, material):
        # z points outwards. Run grain along the longest axis on each face.
        size = np.array([w, h, d])
        for axis in range(3):
            a, b = (axis + 1) % 3, (axis + 2) % 3
            for sign in (-1, 1):
                normal = np.eye(3)[axis] * sign
                index = len(pos) + len(vertices)
                for i, j in [(-1,-1), (1,-1), (1,1), (-1,1)]:
                    corner = normal.copy()
                    corner[a], corner[b] = i * sign, j
                    vertices.append([x, y, z] + corner * size * .5)
                    directions.append(normal)
                    u, v = (i, j) if size[a] < size[b] else (j, i)
                    coords.append([(width + 32 + 28*u)/(width + 64), (64*material + 32 + 28*v)/height])
                triangles.extend([[index, index+1, index+2], [index, index+2, index+3]])

    def door(x, bottom, z, width, height):
        y = bottom + height/2
        beam(x, y, z, width, height, .055, 0)
        for i in range(6):
            beam(x + (i-2.5)*width/6, y, z+.03, width/6-.004, height, .024, 1+i%2)
        for sign in (-1, 1):
            beam(x+sign*(width/2+.022), y, z+.018, .05, height, .105, 3)
            level = y+sign*height*.32
            beam(x, level, z+.049, width, .044, .024, 3)
            for k in (-1, 1):
                beam(x+k*width*.39, level, z+.063, .014, .014, .01, 4)
        beam(x, bottom+height, z+.02, width+.15, .057, .12, 1)
        beam(x+width*.29, y, z+.05, .033, .075, .018, 4)
        beam(x+width*.29, y, z+.073, .026, .026, .029, 5)

    def window(x, y, z, w, h):
        beam(x, y, z, w, h, .065, 0)
        for sign in (-1, 1):
            beam(x+sign*w/2, y, z+.033, .035, h, .067, 3)
            beam(x, y+sign*h/2, z+.04, w+.085, .042, .12 if sign < 0 else .08, 1)
            for row in (-1, 1):
                beam(x+sign*w*.24, y+row*h*.24, z+.034, w*.48, h*.48, .01, 5 if row > 0 else 6)
        beam(x, y, z+.047, .021, h, .025, 3)
        beam(x, y, z+.047, w, .021, .025, 3)

    if name == 'lumberjack':
        door(.265, .045, .335, .315, .565)
        # Rotate only the door on the porch wall from +Z to +X.
        count = len(vertices)
        for array in (vertices, directions):
            for point in array[:count]:
                point[0], point[2] = point[2], -point[0]
        window(-.23, .486, .135, .30, .27)
    elif name == 'sawmill':
        door(.342, .015, .577, .358, .616)
    elif name == 'small_livinghouse':
        for side in (-1, 1):
            window(side*.238, .62, .87, .31, .46)
        for array in (vertices, directions):
            for point in array:
                point[0], point[2] = -point[0], -point[2]

    arrays = [np.vstack((base, extra)).astype(base.dtype) for base, extra in
              zip((pos, normals, uv, faces), (vertices, directions, coords, triangles))]
    assert len(arrays[0]) <= np.iinfo(faces.dtype).max
    data = bytearray()
    for i, values in enumerate(arrays):
        accessor = doc['accessors'][i]
        assert accessor['bufferView'] == i
        accessor['count'] = values.size if i == 3 else len(values)
        doc['bufferViews'][i].update(byteOffset=len(data), byteLength=values.nbytes)
        data.extend(values.tobytes())
        data.extend(b'\0' * (-len(data) % 4))
    doc['bufferViews'][4].update(byteOffset=len(data), byteLength=0)
    # The final yaw is applied in place by the caller. Keep the new views live.
    def vectors(i):
        return np.frombuffer(data, "<f4", arrays[i].size, doc["bufferViews"][i]["byteOffset"]).reshape(-1, 3)
    return data, vectors(0), vectors(1), atlas
