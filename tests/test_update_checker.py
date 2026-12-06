import unittest
from unittest.mock import Mock

from photobound.update_checker import check_for_update, is_newer, parse_version


def payload(tag, body="## Changes\n- test", with_exe=True):
    assets = []
    if with_exe:
        assets.append(
            {
                "name": "PhotoBound.exe",
                "browser_download_url": "https://example.com/PhotoBound.exe",
                "size": 123456,
            }
        )
    return {
        "tag_name": tag,
        "name": f"PhotoBound {tag}",
        "body": body,
        "html_url": "https://github.com/W-Linus/PhotoBound/releases/tag/" + tag,
        "assets": assets,
    }


class UpdateCheckerTests(unittest.TestCase):
    def test_new_version(self):
        result = check_for_update("1.0.1", fetcher=Mock(return_value=payload("v1.0.2")))
        self.assertEqual(result.status, "update")
        self.assertEqual(result.release.version, "1.0.2")
        self.assertEqual(result.release.exe_asset.name, "PhotoBound.exe")
        self.assertIn("Changes", result.release.body)

    def test_already_latest(self):
        result = check_for_update("1.0.1", fetcher=Mock(return_value=payload("v1.0.1")))
        self.assertEqual(result.status, "latest")
        self.assertIsNotNone(result.release)

    def test_network_failure(self):
        fetcher = Mock(side_effect=OSError("network unavailable"))
        result = check_for_update("1.0.1", fetcher=fetcher)
        self.assertEqual(result.status, "error")
        self.assertIn("network unavailable", result.error)
        self.assertIsNone(result.release)

    def test_version_comparison(self):
        self.assertTrue(is_newer("v1.0.2", "1.0.1"))
        self.assertFalse(is_newer("v1.0.1", "1.0.1"))
        self.assertFalse(is_newer("v1.0.0", "1.0.1"))
        self.assertGreater(parse_version("1.0.1"), parse_version("1.0.1-beta"))


if __name__ == "__main__":
    unittest.main()
