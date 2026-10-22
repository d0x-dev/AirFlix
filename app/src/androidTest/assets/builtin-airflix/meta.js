exports.getMeta = ({link}) => ({
  type: "series",
  title: "Playback test series",
  linkList: [
    {title: "Season one", episodesLink: link},
    {title: "Movie version", directLinks: [{title: "Feature cut", link: link + "/feature.mp4"}]}
  ]
});
