Aplikasi HP -> TUN -> hev-socks5-tunnel -> 127.0.0.1:1080 (SocksServer)
                                                 │
                                                 ▼
                                   JSch Session (sudah di-protect)
                                   openChannel("direct-tcpip", destHost, destPort)
                                                 │
                                                 ▼
                                   Server SSH -> Internet
