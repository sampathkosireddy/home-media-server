import pytest

from mediaserver.netinfo import firewall_blocks


@pytest.mark.parametrize("rules,category,expected", [
    ([], "Private", False),
    ([{"Action": "Allow", "Profile": "Private"}], "Private", False),
    ([{"Action": "Block", "Profile": "Private"}], "Private", True),
    ([{"Action": "Block", "Profile": "Private"}], "Public", False),
    ([{"Action": "Block", "Profile": "Domain, Private"}], "Private", True),
    ([{"Action": "Block", "Profile": "Any"}], "Public", True),
    ([{"Action": "Block", "Profile": "Domain"}], "DomainAuthenticated", True),
    # Block wins even when an Allow rule exists too.
    ([{"Action": "Allow", "Profile": "Private"}, {"Action": "Block", "Profile": "Private"}], "Private", True),
    ([{"Action": "Block", "Profile": "Private"}], None, False),
])
def test_firewall_blocks(rules, category, expected):
    assert firewall_blocks(rules, category) is expected
