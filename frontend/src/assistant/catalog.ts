export interface ProjectEntry {title:string;details:string;source?:string;download?:string}
export const PROJECTS:Record<string,ProjectEntry>={
  blog:{title:'个人博客',details:'/articles/building-my-island'},
  'lamar-pet':{title:'Lamar Pet',details:'/projects#lamar-pet',source:'https://github.com/lamar666666/lamar-pet',download:'https://github.com/lamar666666/lamar-pet/releases/latest/download/lamar-pet.exe'},
  'dsh-island-theme':{title:'ISLAND Harness 主题',details:'/projects#dsh-island-theme',source:'https://github.com/lamar666666/dsh-island-theme',download:'https://github.com/lamar666666/dsh-island-theme/releases/download/v1.4.1/dsh-island-theme-1.4.1.tgz'},
  atlas:{title:'岛图',details:'/atlas'}
}
export const GAMES={duck:{title:'别惹这群鸭',href:'/games/duck/'},garden:{title:'小幽灵花园',href:'/games/garden/'}} as const
