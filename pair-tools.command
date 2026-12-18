#!/bin/zsh
set -eu
print 'Enable project file reads, Git writes, shell access and T3 desktop previews for this game profile.'
print 'Only continue if you trust every installed mod. The standard pairing does not need these permissions.'
read -r 'answer?Type ENABLE to continue: '
[[ "$answer" == ENABLE ]] || exit 0
exec "${0:A:h}/pair.command" --tools
