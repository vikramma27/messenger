"""No marks of an unfinished merge in tracked files. They once stood in two documents of a commit, and every other check was content with them."""
import re

from common import lines, tracked

MARK = re.compile(r"^(<{7}|>{7}|\|{7}) \S")


def check():
    return [(path, n, "a merge was not finished here") for path in tracked() for n, line in lines(path) if MARK.match(line)]
