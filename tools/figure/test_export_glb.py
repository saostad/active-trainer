"""In-memory regression checks for removing an exercise and exporting the remaining library."""

import io
import struct
import unittest

from export_glb import Library


def sample(name, height):
    # Same stream as ExportMotions.kt, with one joint and two samples.
    header = struct.pack(">H", len(name)) + name.encode() + struct.pack(">I", 2)
    return header + b"".join(struct.pack(">8f", t, 0, height + t, 0, 0, 0, 0, 1) for t in (0, 1))


def library(data):
    result = Library()
    result.doc["nodes"] = [dict(name="pelvis", rotation=[0, 0, 0, 1], translation=[0, 0, 0]), dict(name="mesh")]
    result.motions(io.BytesIO(data))
    return result


class ArchiveTest(unittest.TestCase):
    def test_deleted_move_keeps_its_frames_and_active_move_updates(self):
        old = library(sample("squat", 1) + sample("jump", 2))
        current = library(sample("jump", 3))
        current.retain_archived(io.BytesIO(old.pack()))
        self.assertEqual(["jump", "squat"], [a["name"] for a in current.doc["animations"]])
        for action, expected in zip(current.doc["animations"], (3, 1)):
            output = action["samplers"][0]["output"]
            view = current.doc["accessors"][output]["bufferView"]
            offset = current.doc["bufferViews"][view]["byteOffset"]
            self.assertEqual((0, expected, 0, 0, expected + 1, 0), struct.unpack_from("<6f", current.blob, offset))

    def test_incompatible_rig_rejects_old_animation(self):
        old = library(sample("squat", 1))
        current = library(sample("jump", 2))
        current.doc["nodes"][0]["name"] = "other"
        with self.assertRaisesRegex(ValueError, "Retarget archived action squat"):
            current.retain_archived(io.BytesIO(old.pack()))
