import unittest
from promote import Refused, plan, version_code


def release(code, status="completed", **more):
    return {"name": str(code), "versionCodes": [str(code)], "status": status, **more}


def tracks(internal, production=()):
    return [{"track": "internal", "releases": internal}, {"track": "production", "releases": list(production)}]


class PromoteTest(unittest.TestCase):
    def refused(self, *args):
        with self.assertRaises(Refused):
            plan(*args)

    def test_version_code(self):
        self.assertEqual(10203, version_code("1.2.3"))
        for bad in ("1.2", "v1.2.3", "1.100.0", "1.2.3; ls"):
            with self.assertRaises(Refused):
                version_code(bad)

    def test_first_release_goes_to_everyone(self):
        self.assertEqual([release(10001)], plan(tracks([release(10001)]), 10001, 100))
        self.refused(tracks([release(10001)]), 10001, 20)

    def test_staged_release_keeps_the_old_one(self):
        t = tracks([release(10100)], [release(10001)])
        self.assertEqual([release(10100, "inProgress", userFraction=0.2), release(10001)], plan(t, 10100, 20))

    def test_rollout_only_grows(self):
        t = tracks([release(10100)], [release(10100, "inProgress", userFraction=0.5), release(10001)])
        self.assertEqual([release(10100)], plan(t, 10100, 100))
        self.refused(t, 10100, 20)

    def test_refuses_untested_old_and_finished(self):
        self.refused(tracks([release(10100, "draft")]), 10100, 100)
        self.refused(tracks([release(10001)]), 10100, 100)
        self.refused(tracks([release(10001)], [release(10100)]), 10001, 100)
        self.refused(tracks([release(10001)], [release(10001)]), 10001, 100)


if __name__ == "__main__":
    unittest.main()
