# Unpacks ARCHIVE to the folder TO, without the archive's own top folder.
file(REMOVE_RECURSE "${TO}" unpacked)
file(ARCHIVE_EXTRACT INPUT "${ARCHIVE}" DESTINATION unpacked)
file(GLOB content unpacked/*)
file(RENAME "${content}" "${TO}")
file(REMOVE_RECURSE unpacked)
