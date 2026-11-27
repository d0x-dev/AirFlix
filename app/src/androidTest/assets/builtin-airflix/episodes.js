exports.getEpisodes = ({url}) => [1, 2].map(n => ({
  title: "Episode " + n, link: url + "/episode-" + n
}));
