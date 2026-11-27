exports.getStream = ({link}) => [
  {link: link + (link.endsWith("episode-1") ? "/slow.mp4" : "/offline.mp4"), server: "Primary"},
  {link: link + "/video.mp4", server: "Backup", headers: {"X-Playback-Test": "episode"}}
];
