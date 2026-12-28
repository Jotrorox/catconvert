# Lets Kvazaar encode more than once per app start. It destroys the locks of its training
# files after each picture, even though it only creates them when it writes such files, and
# Android stops the app when a lock is destroyed twice. Runs in Kvazaar's source folder.
file(READ src/rdo.c code)
string(REPLACE "if (curr_mtx != NULL) {" "if (curr != NULL) {" patched "${code}")
if(NOT patched MATCHES "if \\(curr != NULL\\) {\n      pthread_mutex_destroy")
  message(FATAL_ERROR "Kvazaar's kvz_close_rdcost_outfiles has changed, check whether it still needs this")
endif()
file(WRITE src/rdo.c "${patched}")
