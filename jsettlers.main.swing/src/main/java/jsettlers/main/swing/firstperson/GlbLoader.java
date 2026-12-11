package jsettlers.main.swing.firstperson;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal GLB (binary glTF) loader for a single textured mesh primitive, written for the
 * sprite-to-3D prototype (models exported by Blender). Supports POSITION/NORMAL/TEXCOORD_0,
 * uint16/uint32 indices and one embedded PNG/JPEG base-color image. No external dependencies.
 */
public final class GlbLoader {

	public static final class Model {
		public float[] positions; // xyz per vertex (glTF Y-up)
		public float[] normals;
		public float[] uvs;
		public int[] indices;
		public byte[] imageBytes; // png/jpeg of base color texture, may be null
		public float[] bboxMin;
		public float[] bboxMax;
	}

	private GlbLoader() {
	}

	public static Model load(Path path) throws IOException {
		byte[] data = Files.readAllBytes(path);
		if (data.length < 20 || data[0] != 'g' || data[1] != 'l' || data[2] != 'T' || data[3] != 'F')
			throw new IOException("not a GLB file: " + path);
		int jsonLen = getIntLE(data, 12);
		String json = new String(data, 20, jsonLen, java.nio.charset.StandardCharsets.UTF_8);
		int binStart = 20 + jsonLen + 8;
		int binLen = getIntLE(data, 20 + jsonLen);
		Object root = new JsonParser(json).parse();
		Map<String, Object> gltf = asMap(root);
		List<Object> bufferViews = asList(gltf.get("bufferViews"));
		List<Object> accessors = asList(gltf.get("accessors"));
		List<Object> meshes = asList(gltf.get("meshes"));
		if (meshes == null || meshes.isEmpty()) throw new IOException("no mesh in " + path);
		Map<String, Object> prim = asMap(asList(asMap(meshes.get(0)).get("primitives")).get(0));
		Map<String, Object> attrs = asMap(prim.get("attributes"));

		Model m = new Model();
		m.positions = readAccessor(data, binStart, bufferViews, accessors, asInt(attrs.get("POSITION")), 3);
		if (attrs.containsKey("NORMAL"))
			m.normals = readAccessor(data, binStart, bufferViews, accessors, asInt(attrs.get("NORMAL")), 3);
		if (attrs.containsKey("TEXCOORD_0"))
			m.uvs = readAccessor(data, binStart, bufferViews, accessors, asInt(attrs.get("TEXCOORD_0")), 2);
		m.indices = readIndices(data, binStart, bufferViews, accessors, asInt(prim.get("indices")));
		m.bboxMin = new float[]{Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
		m.bboxMax = new float[]{-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
		for (int i = 0; i < m.positions.length; i += 3) {
			for (int a = 0; a < 3; a++) {
				m.bboxMin[a] = Math.min(m.bboxMin[a], m.positions[i + a]);
				m.bboxMax[a] = Math.max(m.bboxMax[a], m.positions[i + a]);
			}
		}
		// embedded texture image (via material baseColorTexture)
		try {
			List<Object> materials = asList(gltf.get("materials"));
			List<Object> images = asList(gltf.get("images"));
			if (materials != null && images != null && !materials.isEmpty()) {
				Map<String, Object> mat = asMap(materials.get(0));
				Map<String, Object> pbr = asMap(mat.get("pbrMetallicRoughness"));
				Map<String, Object> tex = pbr == null ? null : asMap(pbr.get("baseColorTexture"));
				if (tex != null) {
					int texIdx = asInt(tex.get("index"));
					Map<String, Object> texDef = asMap(asList(gltf.get("textures")).get(texIdx));
					Map<String, Object> imgDef = asMap(images.get(asInt(texDef.get("source"))));
					int bv = asInt(imgDef.get("bufferView"));
					Map<String, Object> bvDef = asMap(bufferViews.get(bv));
					int off = asIntOr(bvDef.get("byteOffset"), 0);
					int len = asInt(bvDef.get("byteLength"));
					m.imageBytes = new byte[len];
					System.arraycopy(data, binStart + off, m.imageBytes, 0, len);
				}
			}
		} catch (Exception ignored) {
			m.imageBytes = null;
		}
		// referenced bin length sanity (binLen unused beyond bounds checks in accessors)
		if (binLen < 0) throw new IOException("bad BIN chunk");
		return m;
	}

	private static float[] readAccessor(byte[] data, int binStart, List<Object> bufferViews, List<Object> accessors,
			int accIdx, int comps) {
		Map<String, Object> acc = asMap(accessors.get(accIdx));
		Map<String, Object> bv = asMap(bufferViews.get(asInt(acc.get("bufferView"))));
		int off = binStart + asIntOr(acc.get("byteOffset"), 0) + asIntOr(bv.get("byteOffset"), 0);
		int count = asInt(acc.get("count"));
		int compType = asInt(acc.get("componentType"));
		int stride = asIntOr(bv.get("byteStride"), comps * componentSize(compType));
		float[] out = new float[count * comps];
		ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i < count; i++) {
			int base = off + i * stride;
			for (int c = 0; c < comps; c++) {
				int p = base + c * componentSize(compType);
				switch (compType) {
					case 5126: out[i * comps + c] = buf.getFloat(p); break;
					case 5123: out[i * comps + c] = buf.getShort(p) & 0xFFFF; break;
					case 5125: out[i * comps + c] = buf.getInt(p) & 0xFFFFFFFFL; break;
					case 5121: out[i * comps + c] = buf.get(p) & 0xFF; break;
					case 5122: out[i * comps + c] = buf.getShort(p); break;
					case 5120: out[i * comps + c] = buf.get(p); break;
					default: throw new IllegalArgumentException("unsupported componentType " + compType);
				}
			}
		}
		return out;
	}

	private static int[] readIndices(byte[] data, int binStart, List<Object> bufferViews, List<Object> accessors, int accIdx) {
		Map<String, Object> acc = asMap(accessors.get(accIdx));
		Map<String, Object> bv = asMap(bufferViews.get(asInt(acc.get("bufferView"))));
		int off = binStart + asIntOr(acc.get("byteOffset"), 0) + asIntOr(bv.get("byteOffset"), 0);
		int count = asInt(acc.get("count"));
		int compType = asInt(acc.get("componentType"));
		int size = componentSize(compType);
		int[] out = new int[count];
		ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i < count; i++) {
			int p = off + i * size;
			switch (compType) {
				case 5125: out[i] = buf.getInt(p); break;
				case 5123: out[i] = buf.getShort(p) & 0xFFFF; break;
				case 5121: out[i] = buf.get(p) & 0xFF; break;
				default: throw new IllegalArgumentException("unsupported index componentType " + compType);
			}
		}
		return out;
	}

	private static int componentSize(int compType) {
		switch (compType) {
			case 5126: case 5125: return 4;
			case 5123: case 5122: return 2;
			case 5121: case 5120: return 1;
			default: throw new IllegalArgumentException("unsupported componentType " + compType);
		}
	}

	private static int getIntLE(byte[] d, int off) {
		return (d[off] & 0xFF) | ((d[off + 1] & 0xFF) << 8) | ((d[off + 2] & 0xFF) << 16) | ((d[off + 3] & 0xFF) << 24);
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> asMap(Object o) { return (Map<String, Object>) o; }

	@SuppressWarnings("unchecked")
	private static List<Object> asList(Object o) { return (List<Object>) o; }

	private static int asInt(Object o) { return ((Number) o).intValue(); }

	private static int asIntOr(Object o, int def) { return o == null ? def : ((Number) o).intValue(); }

	/** Tiny JSON parser (objects/arrays/strings/numbers/bools/null) — enough for glTF JSON chunks. */
	static final class JsonParser {
		private final String s;
		private int i;

		JsonParser(String s) { this.s = s; }

		Object parse() { Object v = value(); skip(); return v; }

		private void skip() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }

		private Object value() {
			skip();
			if (i >= s.length()) return null;
			char c = s.charAt(i);
			switch (c) {
				case '{': return object();
				case '[': return array();
				case '"': return string();
				case 't': expect("true"); return Boolean.TRUE;
				case 'f': expect("false"); return Boolean.FALSE;
				case 'n': expect("null"); return null;
				default: return number();
			}
		}

		private Map<String, Object> object() {
			Map<String, Object> m = new LinkedHashMap<>();
			i++; skip();
			if (i < s.length() && s.charAt(i) == '}') { i++; return m; }
			while (true) {
				skip(); String k = string(); skip();
				if (s.charAt(i) == ':') i++;
				m.put(k, value()); skip();
				if (s.charAt(i) == ',') { i++; continue; }
				if (s.charAt(i) == '}') { i++; }
				return m;
			}
		}

		private List<Object> array() {
			List<Object> l = new ArrayList<>();
			i++; skip();
			if (i < s.length() && s.charAt(i) == ']') { i++; return l; }
			while (true) {
				l.add(value()); skip();
				if (s.charAt(i) == ',') { i++; continue; }
				if (s.charAt(i) == ']') { i++; }
				return l;
			}
		}

		private String string() {
			StringBuilder sb = new StringBuilder();
			i++; // quote
			while (i < s.length()) {
				char c = s.charAt(i++);
				if (c == '"') break;
				if (c == '\\' && i < s.length()) {
					char e = s.charAt(i++);
					switch (e) {
						case 'n': sb.append('\n'); break;
						case 't': sb.append('\t'); break;
						case 'r': sb.append('\r'); break;
						case 'u': sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
						default: sb.append(e);
					}
				} else sb.append(c);
			}
			return sb.toString();
		}

		private Number number() {
			int start = i;
			while (i < s.length() && "-+0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
			String t = s.substring(start, i);
			try { return Long.parseLong(t); } catch (NumberFormatException ex) { return Double.parseDouble(t); }
		}

		private void expect(String lit) {
			if (!s.startsWith(lit, i)) throw new IllegalArgumentException("bad json at " + i);
			i += lit.length();
		}
	}
}
