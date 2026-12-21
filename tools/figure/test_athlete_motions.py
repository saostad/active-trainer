"""Check the actual motion tracks distributed to other projects, in model metres."""

import json
import struct
import unittest

from export_glb import LIBRARY


class AthleteMotionsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        glb = LIBRARY.read_bytes()
        size, = struct.unpack_from("<I", glb, 12)
        cls.doc = json.loads(glb[20:20 + size])
        cls.blob = memoryview(glb)[28 + size:]
        cls.actions = {a["name"]: a for a in cls.doc["animations"]}

    def track(self, action, channel):
        output = action["samplers"][channel["sampler"]]["output"]
        accessor = self.doc["accessors"][output]
        view = self.doc["bufferViews"][accessor["bufferView"]]
        start = view["byteOffset"]
        fmt = {"VEC3": "<3f", "VEC4": "<4f"}[accessor["type"]]
        return struct.iter_unpack(fmt, self.blob[start:start + view["byteLength"]])

    def hips(self, name):
        action = self.actions[name]
        channel = next(c for c in action["channels"] if c["target"]["path"] == "translation")
        self.assertEqual("pelvis", self.doc["nodes"][channel["target"]["node"]]["name"])
        return list(self.track(action, channel))

    def test_every_motion_closes_without_a_jump(self):
        for name, action in self.actions.items():
            for channel in action["channels"]:
                values = list(self.track(action, channel))
                first, last = values[0], values[-1]
                if channel["target"]["path"] == "rotation":
                    # Opposite unit quaternions express the same orientation.
                    self.assertAlmostEqual(1, abs(sum(a * b for a, b in zip(first, last))), places=5, msg=name)
                else:
                    for a, b in zip(first, last):
                        self.assertAlmostEqual(a, b, places=5, msg=name)

    def test_jumps_lift_the_body(self):
        for name in ("workout.JUMPING_JACKS", "circuit.JUMPING_JACK", "circuit.JUMP_ROPE"):
            with self.subTest(move=name):
                heights = [y for _, y, _ in self.hips(name)]
                self.assertGreater(max(heights) - min(heights), 0.1)

    def test_marching_transfers_weight_without_squatting(self):
        for name in ("workout.WARMUP_MARCH", "circuit.MARCH", "relief.HIP_FLEXOR_MARCH"):
            with self.subTest(move=name):
                hips = self.hips(name)
                self.assertGreater(max(x for x, _, _ in hips), 0.05)
                self.assertLess(min(x for x, _, _ in hips), -0.05)
                self.assertGreater(min(y for _, y, _ in hips), 0.97)

    def test_seated_stretches_stay_low(self):
        for name in self.actions:
            if name.startswith("workout.SEATED_") or name == "workout.SUNRISE_STRETCH":
                self.assertLess(max(y for _, y, _ in self.hips(name)), 0.18, name)
