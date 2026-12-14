package jsettlers.main.swing.firstperson;

import jsettlers.common.movable.EDirection;

/** Small textured surfaces built in local space, with four vertices per face. */
final class SpriteMesh {
	final float[] positions, normals, uv;
	final int[] indices;
	private int next;

	SpriteMesh(int faces) {
		positions = new float[faces * 12];
		normals = new float[faces * 12];
		uv = new float[faces * 8];
		indices = new int[faces * 6];
		for (int i = 0, j = 0; i < indices.length; i += 6, j += 4) {
			indices[i] = indices[i+3] = j;
			indices[i+1] = j+1;
			indices[i+2] = indices[i+4] = j+2;
			indices[i+5] = j+3;
		}
	}

	static SpriteMesh quad() {
		SpriteMesh mesh = new SpriteMesh(1);
		mesh.addQuad(-0.5f, 0, 0, 0, 0, 1, 0, 1,
				0.5f, 0, 0, 0, 0, 1, 1, 1,
				0.5f, 1, 0, 0, 0, 1, 1, 0,
				-0.5f, 1, 0, 0, 0, 1, 0, 0);
		return mesh;
	}

	void addQuad(float x0, float y0, float z0, float nx0, float ny0, float nz0, float u0, float v0,
			float x1, float y1, float z1, float nx1, float ny1, float nz1, float u1, float v1,
			float x2, float y2, float z2, float nx2, float ny2, float nz2, float u2, float v2,
			float x3, float y3, float z3, float nx3, float ny3, float nz3, float u3, float v3) {
		vertex(x0, y0, z0, nx0, ny0, nz0, u0, v0);
		vertex(x1, y1, z1, nx1, ny1, nz1, u1, v1);
		vertex(x2, y2, z2, nx2, ny2, nz2, u2, v2);
		vertex(x3, y3, z3, nx3, ny3, nz3, u3, v3);
	}

	private void vertex(float x, float y, float z, float nx, float ny, float nz, float u, float v) {
		int i = next++;
		positions[3*i] = x;
		positions[3*i+1] = y;
		positions[3*i+2] = z;
		normals[3*i] = nx;
		normals[3*i+1] = ny;
		normals[3*i+2] = nz;
		uv[2*i] = u;
		uv[2*i+1] = v;
	}

	static SpriteMesh donkey(LiveSettlerTextureCache.Entry entry, EDirection frame) {
		// Diagonal frames put the two pairs of hooves about 10 pixels apart
		// vertically. Undo that foreshortening around the original map anchor.
		int sign = Integer.signum(frame.gridDeltaY) * (frame.ordinal() < 3 ? 1 : -1);
		SpriteMesh mesh = new SpriteMesh(16);
		for (int column = 0; column < 16; column++) {
			for (int corner = 0; corner < 4; corner++) {
				float u = (column + (corner == 1 || corner == 2 ? 1 : 0)) / 16f;
				float v = corner < 2 ? 1 : 0;
				float x = entry.left + u * entry.width;
				float lift = sign * Math.max(-5, Math.min(5, x * .73f));
				float y = -entry.top - v * entry.height + lift;
				mesh.vertex(x, y, lift / (float)Math.sin(WorldGrid.PITCH), 0, 0, 1, u, v);
			}
		}
		return mesh;
	}

	static SpriteMesh log() {
		// Native 26x20 trunk atlas: bark rows 0..11 -> v=[0..0.60], cut end x=0..7, y=12..19 -> u=[0..0.308], v=[0.60..1].
		int sides = 12;
		SpriteMesh mesh = new SpriteMesh(3 * sides);
		for (int k = 0; k < sides; k++) {
			float v0 = 0.015f + 0.57f * (k / (float) sides);
			float v1 = 0.015f + 0.57f * ((k + 1) / (float) sides);
			for (int face = -1; face <= 1; face++) {
				for (int i = 0; i < 4; i++) {
					boolean first = i == 0 || i == 3;
					boolean nextEdge = i >= 2;
					double a = (k + (nextEdge ? 1 : 0)) * 2 * Math.PI / sides;
					float y = (float) Math.cos(a), z = (float) Math.sin(a);
					if (face == 0) {
						mesh.vertex(first ? 0.5f : -0.5f, 0.5f * y, 0.5f * z, 0, y, z,
								first ? 0.98f : 0.02f, nextEdge ? v1 : v0);
					} else {
						float r = first ? 0 : 1;
						mesh.vertex(0.5f * face, 0.5f * y * r, 0.5f * z * r * face, face, 0, 0,
								0.1538f + 0.130f * z * r, 0.80f - 0.170f * y * r);
					}
				}
			}
		}
		return mesh;
	}

	static SpriteMesh plank() {
		// Native 26x20 plank atlas unwarped directly from 2D PLANK x1:
		// top/bottom rows 0..5 -> v=[0.02..0.28], shaded sides rows 6..10 -> v=[0.32..0.53],
		// cut ends x=0..7, y=11..19 -> u=[0.02..0.29], v=[0.57..0.98].
		SpriteMesh mesh = new SpriteMesh(6);
		// Top (+Y)
		mesh.vertex(-0.5f,  0.5f, -0.5f, 0,  1, 0, 0.02f, 0.02f);
		mesh.vertex(-0.5f,  0.5f,  0.5f, 0,  1, 0, 0.02f, 0.28f);
		mesh.vertex( 0.5f,  0.5f,  0.5f, 0,  1, 0, 0.98f, 0.28f);
		mesh.vertex( 0.5f,  0.5f, -0.5f, 0,  1, 0, 0.98f, 0.02f);
		// Bottom (-Y)
		mesh.vertex(-0.5f, -0.5f,  0.5f, 0, -1, 0, 0.02f, 0.28f);
		mesh.vertex(-0.5f, -0.5f, -0.5f, 0, -1, 0, 0.02f, 0.02f);
		mesh.vertex( 0.5f, -0.5f, -0.5f, 0, -1, 0, 0.98f, 0.02f);
		mesh.vertex( 0.5f, -0.5f,  0.5f, 0, -1, 0, 0.98f, 0.28f);
		// Front side (+Z)
		mesh.vertex(-0.5f,  0.5f,  0.5f, 0, 0,  1, 0.02f, 0.32f);
		mesh.vertex(-0.5f, -0.5f,  0.5f, 0, 0,  1, 0.02f, 0.53f);
		mesh.vertex( 0.5f, -0.5f,  0.5f, 0, 0,  1, 0.98f, 0.53f);
		mesh.vertex( 0.5f,  0.5f,  0.5f, 0, 0,  1, 0.98f, 0.32f);
		// Back side (-Z)
		mesh.vertex( 0.5f,  0.5f, -0.5f, 0, 0, -1, 0.02f, 0.32f);
		mesh.vertex( 0.5f, -0.5f, -0.5f, 0, 0, -1, 0.02f, 0.53f);
		mesh.vertex(-0.5f, -0.5f, -0.5f, 0, 0, -1, 0.98f, 0.53f);
		mesh.vertex(-0.5f,  0.5f, -0.5f, 0, 0, -1, 0.98f, 0.32f);
		// Cut end (+X)
		mesh.vertex( 0.5f,  0.5f,  0.5f,  1, 0, 0, 0.02f, 0.57f);
		mesh.vertex( 0.5f, -0.5f,  0.5f,  1, 0, 0, 0.02f, 0.98f);
		mesh.vertex( 0.5f, -0.5f, -0.5f,  1, 0, 0, 0.29f, 0.98f);
		mesh.vertex( 0.5f,  0.5f, -0.5f,  1, 0, 0, 0.29f, 0.57f);
		// Cut end (-X)
		mesh.vertex(-0.5f,  0.5f, -0.5f, -1, 0, 0, 0.02f, 0.57f);
		mesh.vertex(-0.5f, -0.5f, -0.5f, -1, 0, 0, 0.02f, 0.98f);
		mesh.vertex(-0.5f, -0.5f,  0.5f, -1, 0, 0, 0.29f, 0.98f);
		mesh.vertex(-0.5f,  0.5f,  0.5f, -1, 0, 0, 0.29f, 0.57f);
		return mesh;
	}
}
